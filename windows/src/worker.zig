//! Everything that waits for the internet happens here, on a thread of its own and one thing after the other.
const std = @import("std");
const fb = @import("firebase.zig");
const google = @import("google.zig");
const Store = @import("store.zig").Store;
const Allocator = std.mem.Allocator;

pub const Job = union(enum) {
    sync,
    push: []const u8,
    sign_in: struct { email: []const u8, password: []const u8, create: bool },
    password_link: []const u8,
    google,
    google_token: []const u8,
    sign_out,
};

pub const State = enum { signed_out, idle, busy, offline, failed };

pub const Worker = struct {
    gpa: Allocator,
    store: *Store,
    root: std.fs.Dir,
    client: fb.Client,
    /// Tells the window that something is different.
    notify: *const fn () void,

    lock: std.Thread.Mutex = .{},
    wake: std.Thread.Condition = .{},
    jobs: std.ArrayListUnmanaged(Job) = .{},
    working: bool = false,

    // For the window, under `lock`
    state: State = .signed_out,
    email: []const u8 = "",
    message: []const u8 = "",
    /// The message is an error of a sign-in and belongs into the dialog.
    asked: bool = false,
    needs_domain: bool = false,
    last_sync: i64 = 0,
    attempt: ?*google.Attempt = null,

    /// Opens the folder of the account that was used last.
    pub fn open(x: *Worker) !void {
        x.client = .{ .gpa = x.gpa, .config = try .load(x.gpa), .store = x.store };
        x.client.account = fb.loadAccount(x.gpa, x.root);
        if (x.client.account) |acc| {
            x.email = acc.email;
            x.state = .idle;
        }
        try x.store.openAccount(if (x.client.account) |acc| acc.uid else "guest");
    }

    pub fn start(x: *Worker) !void {
        (try std.Thread.spawn(.{}, loop, .{x})).detach();
    }

    pub fn add(x: *Worker, job: Job) void {
        x.lock.lock();
        defer x.lock.unlock();
        // The same thing twice in a row is once too often
        for (x.jobs.items) |j| switch (job) {
            .sync => if (j == .sync) return,
            .push => |id| if (j == .push and std.mem.eql(u8, j.push, id)) return,
            else => {},
        };
        const own: Job = switch (job) {
            .push => |s| .{ .push = x.gpa.dupe(u8, s) catch return },
            .password_link => |s| .{ .password_link = x.gpa.dupe(u8, s) catch return },
            .google_token => |s| .{ .google_token = x.gpa.dupe(u8, s) catch return },
            .sign_in => |s| .{ .sign_in = .{ .email = x.gpa.dupe(u8, s.email) catch return, .password = x.gpa.dupe(u8, s.password) catch return, .create = s.create } },
            else => job,
        };
        x.jobs.append(x.gpa, own) catch return;
        x.wake.signal();
    }

    pub fn isDone(x: *Worker) bool {
        x.lock.lock();
        defer x.lock.unlock();
        return x.jobs.items.len == 0 and !x.working;
    }

    fn set(x: *Worker, state: State, message: []const u8, asked: bool) void {
        x.lock.lock();
        x.state = state;
        x.message = x.gpa.dupe(u8, message) catch "";
        x.asked = asked;
        x.lock.unlock();
        x.notify();
    }

    fn loop(x: *Worker) void {
        while (true) {
            x.lock.lock();
            while (x.jobs.items.len == 0) x.wake.wait(&x.lock);
            const job = x.jobs.orderedRemove(0);
            x.working = true;
            x.lock.unlock();
            x.run(job);
            x.lock.lock();
            x.working = false;
            x.lock.unlock();
        }
    }

    fn resting(x: *Worker) State {
        return if (x.client.account == null) .signed_out else .idle;
    }

    fn run(x: *Worker, job: Job) void {
        switch (job) {
            .sync => x.sync(),
            .push => |id| {
                if (x.client.account == null) return;
                x.set(.busy, "Saving to the cloud", false);
                if (x.client.push(id)) |_| x.settled() else |e| x.failed(e, false);
            },
            .sign_in => |s| {
                x.set(.busy, "Signing in", true);
                x.client.signIn(s.email, s.password, s.create) catch |e| return x.failed(e, true);
                x.signedIn();
            },
            .password_link => |email| {
                x.set(.busy, "Sending", true);
                x.client.sendPasswordLink(email) catch |e| return x.failed(e, true);
                x.set(x.resting(), "Check your email. The link lets you set a password for this account.", true);
            },
            .google => x.startGoogle(),
            .google_token => |t| {
                x.set(.busy, "Signing in", true);
                x.client.signInWithRefreshToken(t) catch |e| return x.failed(e, true);
                x.signedIn();
            },
            .sign_out => {
                x.client.signOut();
                fb.saveAccount(x.gpa, x.root, null) catch {};
                x.store.openAccount("guest") catch |e| return x.failed(e, true);
                x.lock.lock();
                x.email = "";
                x.lock.unlock();
                x.set(.signed_out, "", false);
            },
        }
    }

    fn signedIn(x: *Worker) void {
        const acc = x.client.account.?;
        x.store.openAccount(acc.uid) catch |e| return x.failed(e, true);
        x.store.adoptGuest() catch {}; // They stay where they are and are tried again next time
        fb.saveAccount(x.gpa, x.root, acc) catch {};
        x.lock.lock();
        x.email = acc.email;
        x.lock.unlock();
        x.sync();
    }

    fn sync(x: *Worker) void {
        const acc = x.client.account orelse return;
        x.set(.busy, "Syncing", false);
        if (x.client.sync()) |_| {
            x.lock.lock();
            x.last_sync = std.time.timestamp();
            x.lock.unlock();
            x.settled();
        } else |e| x.failed(e, false);
        if (x.client.account) |now| if (!std.mem.eql(u8, now.refreshToken, acc.refreshToken)) {
            fb.saveAccount(x.gpa, x.root, now) catch {};
        };
    }

    fn settled(x: *Worker) void {
        x.set(.idle, x.client.said(), false);
    }

    fn failed(x: *Worker, e: anyerror, asked: bool) void {
        switch (e) {
            error.Offline => x.set(if (asked) x.resting() else .offline, "No connection. Your notes are safe on this computer.", asked),
            error.ChangedThere => {
                // Someone else was faster. A sync brings both together.
                x.add(.sync);
                x.set(.idle, "", false);
            },
            error.SignedOut => x.set(.failed, "Please sign in again to go on syncing.", false),
            error.Refused, error.Incomplete => x.set(if (asked) x.resting() else .failed, x.client.said(), asked),
            else => x.set(.failed, @errorName(e), asked),
        }
    }

    fn startGoogle(x: *Worker) void {
        x.set(.busy, "Opening your browser", true);
        const allowed = x.client.allowsLocalhost();
        x.lock.lock();
        x.needs_domain = !allowed;
        if (x.attempt) |old| old.cancelled.store(true, .monotonic);
        x.attempt = null;
        x.lock.unlock();
        if (!allowed) return x.set(x.resting(), "Google sign-in needs one setting in Firebase first: add localhost under Authorized domains. Or use the email and password below.", true);
        const attempt = x.gpa.create(google.Attempt) catch return;
        attempt.* = google.Attempt.start(x.client.config) catch |e| return x.failed(e, true);
        const t = std.Thread.spawn(.{}, awaitGoogle, .{ x, attempt }) catch |e| return x.failed(e, true);
        t.detach();
        x.lock.lock();
        x.attempt = attempt;
        x.lock.unlock();
        attempt.openBrowser() catch {};
        x.set(x.resting(), "Finish signing in in your browser.", true);
    }

    fn awaitGoogle(x: *Worker, attempt: *google.Attempt) void {
        const token = attempt.wait(x.gpa) catch return;
        x.add(.{ .google_token = token });
    }
};
