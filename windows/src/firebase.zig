//! Firebase Auth and Cloud Firestore over their REST interface: the same project, the same documents and the same rules
//! as the Android app. See FirebaseSyncRepository.kt, which this follows step by step.
const std = @import("std");
const http = @import("http.zig");
const model = @import("model.zig");
const ps = @import("pagesync.zig");
const Store = @import("store.zig").Store;
const w = @import("win.zig");
const Allocator = std.mem.Allocator;
const Value = std.json.Value;

/// The same file that the Android app is built with.
const services = @embedFile("google-services.json");

pub const Config = struct {
    key: []const u8,
    project: []const u8,
    auth: []const u8 = "https://identitytoolkit.googleapis.com",
    token: []const u8 = "https://securetoken.googleapis.com",
    firestore: []const u8 = "https://firestore.googleapis.com",

    pub fn load(a: Allocator) !Config {
        const S = struct {
            project_info: struct { project_id: []const u8 },
            client: []const struct { api_key: []const struct { current_key: []const u8 } },
        };
        const s = try std.json.parseFromSliceLeaky(S, a, services, .{ .ignore_unknown_fields = true });
        var out = Config{ .project = s.project_info.project_id, .key = s.client[s.client.len - 1].api_key[0].current_key };
        // For tests: the names that Firebase's own tools use for its emulators
        if (std.process.getEnvVarOwned(a, "FIREBASE_AUTH_EMULATOR_HOST") catch null) |h| {
            out.auth = try std.fmt.allocPrint(a, "http://{s}/identitytoolkit.googleapis.com", .{h});
            out.token = try std.fmt.allocPrint(a, "http://{s}/securetoken.googleapis.com", .{h});
        }
        if (std.process.getEnvVarOwned(a, "FIRESTORE_EMULATOR_HOST") catch null) |h| out.firestore = try std.fmt.allocPrint(a, "http://{s}", .{h});
        if (std.process.getEnvVarOwned(a, "GCLOUD_PROJECT") catch null) |p| out.project = p;
        return out;
    }
};

pub const Account = struct { uid: []const u8 = "", email: []const u8 = "", refreshToken: []const u8 = "" };

const Doc = struct {
    fields: Value,
    update_time: []const u8,
    name: []const u8,

    fn id(d: Doc) []const u8 {
        return d.name[(std.mem.lastIndexOfScalar(u8, d.name, '/') orelse return d.name) + 1 ..];
    }
    fn get(d: Doc, key: []const u8, kind: []const u8) ?Value {
        if (d.fields != .object) return null;
        const f = d.fields.object.get(key) orelse return null;
        return if (f == .object) f.object.get(kind) else null;
    }
    fn string(d: Doc, key: []const u8) ?[]const u8 {
        const v = d.get(key, "stringValue") orelse return null;
        return if (v == .string) v.string else null;
    }
    fn int(d: Doc, key: []const u8) ?i64 {
        const v = d.get(key, "integerValue") orelse return null;
        return switch (v) {
            .string => |s| std.fmt.parseInt(i64, s, 10) catch null,
            .integer => |i| i,
            else => null,
        };
    }
    fn boolean(d: Doc, key: []const u8) ?bool {
        const v = d.get(key, "booleanValue") orelse return null;
        return if (v == .bool) v.bool else null;
    }
    fn updatedAt(d: Doc) i64 {
        return d.int("updatedAt") orelse 0;
    }
};

/// The fields of a document on the way to the cloud.
const Fields = struct {
    out: std.ArrayList(u8),
    names: std.ArrayList([]const u8),

    fn init(a: Allocator) Fields {
        return .{ .out = .init(a), .names = .init(a) };
    }
    fn put(f: *Fields, key: []const u8, v: anytype) !void {
        const writer = f.out.writer();
        if (f.names.items.len > 0) try writer.writeByte(',');
        try f.names.append(key);
        try writer.print("\"{s}\":", .{key});
        if (@typeInfo(@TypeOf(v)) == .int) return writer.print("{{\"integerValue\":\"{d}\"}}", .{v});
        switch (@TypeOf(v)) {
            bool => try writer.print("{{\"booleanValue\":{}}}", .{v}),
            ?i64 => if (v) |x| try writer.print("{{\"integerValue\":\"{d}\"}}", .{x}) else try writer.writeAll("{\"nullValue\":null}"),
            []const u8 => {
                try writer.writeAll("{\"stringValue\":");
                try std.json.stringify(v, .{}, writer);
                try writer.writeByte('}');
            },
            ?[]const u8 => if (v) |x| {
                try writer.writeAll("{\"stringValue\":");
                try std.json.stringify(x, .{}, writer);
                try writer.writeByte('}');
            } else try writer.writeAll("{\"nullValue\":null}"),
            else => @compileError("no such field"),
        }
    }
};

/// What must still be true in the cloud for a write to count. Otherwise someone else was faster.
const Expect = union(enum) { nothing, absent, unchanged_since: []const u8 };

pub const Client = struct {
    gpa: Allocator,
    config: Config,
    store: *Store,
    account: ?Account = null,
    id_token: []const u8 = "",
    token_until: i64 = 0,
    /// What the server said when it refused something, for people to read.
    message: [300]u8 = undefined,
    message_len: usize = 0,
    /// Shows how far a sync has come.
    progress: ?*const fn (done: usize, all: usize) void = null,

    pub fn said(x: *const Client) []const u8 {
        return x.message[0..x.message_len];
    }
    fn say(x: *Client, words: []const u8) void {
        x.message_len = @min(words.len, x.message.len);
        @memcpy(x.message[0..x.message_len], words[0..x.message_len]);
    }

    // ------------------------------------------------------------ account

    fn authCall(x: *Client, a: Allocator, what: []const u8, body: anytype) !Value {
        const url = try std.fmt.allocPrint(a, "{s}/v1/accounts:{s}?key={s}", .{ x.config.auth, what, x.config.key });
        const r = try http.request(a, "POST", url, null, "application/json", try std.json.stringifyAlloc(a, body, .{}));
        const v = std.json.parseFromSliceLeaky(Value, a, r.body, .{}) catch return error.Refused;
        if (r.status == 200) return v;
        x.say(friendly(errorText(v)));
        return error.Refused;
    }

    pub fn signIn(x: *Client, email: []const u8, password: []const u8, create: bool) !void {
        var arena = std.heap.ArenaAllocator.init(x.gpa);
        defer arena.deinit();
        const v = try x.authCall(arena.allocator(), if (create) "signUp" else "signInWithPassword", .{ .email = email, .password = password, .returnSecureToken = true });
        try x.adopt(.{ .uid = text(v, "localId"), .email = text(v, "email"), .refreshToken = text(v, "refreshToken") });
    }

    /// Sends a link with which a password can be set, also for an account that so far only has Google.
    pub fn sendPasswordLink(x: *Client, email: []const u8) !void {
        var arena = std.heap.ArenaAllocator.init(x.gpa);
        defer arena.deinit();
        _ = try x.authCall(arena.allocator(), "sendOobCode", .{ .requestType = "PASSWORD_RESET", .email = email });
    }

    /// Whether Firebase lets a page on this computer sign in with Google.
    pub fn allowsLocalhost(x: *Client) bool {
        var arena = std.heap.ArenaAllocator.init(x.gpa);
        defer arena.deinit();
        const a = arena.allocator();
        const url = std.fmt.allocPrint(a, "{s}/v1/projects?key={s}", .{ x.config.auth, x.config.key }) catch return true;
        const r = http.request(a, "GET", url, null, null, "") catch return true;
        return r.status != 200 or std.mem.indexOf(u8, r.body, "\"localhost\"") != null;
    }

    /// A refresh token that came from the browser. The server tells whose it is.
    pub fn signInWithRefreshToken(x: *Client, token: []const u8) !void {
        try x.adopt(.{ .refreshToken = token });
        errdefer x.signOut();
        var arena = std.heap.ArenaAllocator.init(x.gpa);
        defer arena.deinit();
        const a = arena.allocator();
        try x.refresh(a);
        const v = try x.authCall(a, "lookup", .{ .idToken = x.id_token });
        const users = v.object.get("users") orelse return error.Refused;
        x.account.?.email = try x.gpa.dupe(u8, text(users.array.items[0], "email"));
    }

    pub fn adopt(x: *Client, acc: Account) !void {
        x.account = try model.dupe(x.gpa, acc);
        x.token_until = 0;
    }

    pub fn signOut(x: *Client) void {
        x.account = null;
        x.token_until = 0;
    }

    fn refresh(x: *Client, a: Allocator) !void {
        const acc = &(x.account orelse return error.SignedOut);
        const url = try std.fmt.allocPrint(a, "{s}/v1/token?key={s}", .{ x.config.token, x.config.key });
        const body = try std.fmt.allocPrint(a, "grant_type=refresh_token&refresh_token={s}", .{acc.refreshToken});
        const r = try http.request(a, "POST", url, null, "application/x-www-form-urlencoded", body);
        const v = std.json.parseFromSliceLeaky(Value, a, r.body, .{}) catch return error.Offline;
        if (r.status != 200) {
            x.say(friendly(errorText(v)));
            return if (r.status == 400 or r.status == 403) error.SignedOut else error.Refused;
        }
        x.id_token = try x.gpa.dupe(u8, text(v, "id_token"));
        x.token_until = std.time.timestamp() + (std.fmt.parseInt(i64, text(v, "expires_in"), 10) catch 3600) - 300;
        const uid = text(v, "user_id");
        if (acc.uid.len == 0) acc.uid = try x.gpa.dupe(u8, uid) else if (uid.len > 0 and !std.mem.eql(u8, uid, acc.uid)) return error.SignedOut;
        const next = text(v, "refresh_token");
        if (next.len > 0 and !std.mem.eql(u8, next, acc.refreshToken)) acc.refreshToken = try x.gpa.dupe(u8, next);
    }

    // ------------------------------------------------------------ documents

    fn base(x: *Client, a: Allocator) ![]const u8 {
        return std.fmt.allocPrint(a, "projects/{s}/databases/(default)/documents", .{x.config.project});
    }

    fn docName(x: *Client, a: Allocator, path: []const u8) ![]const u8 {
        return std.fmt.allocPrint(a, "{s}/users/{s}/{s}", .{ try x.base(a), x.account.?.uid, path });
    }

    /// A name as part of an address.
    fn escaped(a: Allocator, name: []const u8) ![]const u8 {
        var out = std.ArrayList(u8).init(a);
        for (name) |b| {
            if (std.ascii.isAlphanumeric(b) or std.mem.indexOfScalar(u8, "-_.~/()", b) != null) try out.append(b) else try out.writer().print("%{X:0>2}", .{b});
        }
        return out.toOwnedSlice();
    }

    fn call(x: *Client, a: Allocator, method: []const u8, url: []const u8, body: []const u8) !http.Response {
        if (std.time.timestamp() >= x.token_until) try x.refresh(a);
        const r = try http.request(a, method, url, x.id_token, if (body.len > 0) "application/json" else null, body);
        if (r.status == 200 or r.status == 404) return r;
        const v = std.json.parseFromSliceLeaky(Value, a, r.body, .{}) catch return error.Offline;
        x.say(errorText(if (v == .array and v.array.items.len > 0) v.array.items[0] else v));
        if (r.status == 401) x.token_until = 0;
        // A condition did not hold: the document was changed by another device in the meantime
        if (r.status == 409 or (r.status == 400 and std.mem.indexOf(u8, r.body, "FAILED_PRECONDITION") != null)) return error.ChangedThere;
        return error.Refused;
    }

    fn toDoc(v: Value) !Doc {
        if (v != .object) return error.Refused;
        return .{ .fields = v.object.get("fields") orelse .null, .update_time = text(v, "updateTime"), .name = text(v, "name") };
    }

    fn getDoc(x: *Client, a: Allocator, path: []const u8, only: ?[]const u8) !?Doc {
        const mask = if (only) |o| try std.fmt.allocPrint(a, "?mask.fieldPaths={s}", .{o}) else "";
        const url = try std.fmt.allocPrint(a, "{s}/v1/{s}{s}", .{ x.config.firestore, try escaped(a, try x.docName(a, path)), mask });
        const r = try x.call(a, "GET", url, "");
        if (r.status == 404) return null;
        return try toDoc(try std.json.parseFromSliceLeaky(Value, a, r.body, .{}));
    }

    fn list(x: *Client, a: Allocator, path: []const u8, only: ?[]const u8) ![]Doc {
        var out = std.ArrayList(Doc).init(a);
        var next: []const u8 = "";
        while (true) {
            const mask = if (only) |o| try std.fmt.allocPrint(a, "&mask.fieldPaths={s}", .{o}) else "";
            const url = try std.fmt.allocPrint(a, "{s}/v1/{s}?pageSize=300{s}{s}{s}", .{
                x.config.firestore, try escaped(a, try x.docName(a, path)),          mask,
                if (next.len > 0) "&pageToken=" else "", try escaped(a, next),
            });
            const r = try x.call(a, "GET", url, "");
            const v = try std.json.parseFromSliceLeaky(Value, a, r.body, .{});
            if (v != .object) return error.Refused;
            if (v.object.get("documents")) |docs| for (docs.array.items) |d| try out.append(try toDoc(d));
            next = text(v, "nextPageToken");
            if (next.len == 0) return out.toOwnedSlice();
        }
    }

    /// Several documents at once. One that is not there is left out.
    fn getMany(x: *Client, a: Allocator, paths: []const []const u8) ![]Doc {
        const names = try a.alloc([]const u8, paths.len);
        for (names, paths) |*n, p| n.* = try x.docName(a, p);
        const url = try std.fmt.allocPrint(a, "{s}/v1/{s}:batchGet", .{ x.config.firestore, try escaped(a, try x.base(a)) });
        const r = try x.call(a, "POST", url, try std.json.stringifyAlloc(a, .{ .documents = names }, .{}));
        const v = try std.json.parseFromSliceLeaky(Value, a, r.body, .{});
        if (v != .array) return error.Refused;
        var out = std.ArrayList(Doc).init(a);
        for (v.array.items) |item| if (item.object.get("found")) |d| try out.append(try toDoc(d));
        return out.toOwnedSlice();
    }

    fn write(x: *Client, a: Allocator, path: []const u8, f: Fields, expect: Expect) ![]const u8 {
        const mask = try std.json.stringifyAlloc(a, f.names.items, .{});
        const name = try model.str(a, try x.docName(a, path));
        const condition = switch (expect) {
            .nothing => "",
            .absent => ",\"currentDocument\":{\"exists\":false}",
            .unchanged_since => |t| try std.fmt.allocPrint(a, ",\"currentDocument\":{{\"updateTime\":\"{s}\"}}", .{t}),
        };
        return std.fmt.allocPrint(a, "{{\"update\":{{\"name\":{s},\"fields\":{{{s}}}}},\"updateMask\":{{\"fieldPaths\":{s}}}{s}}}", .{ name, f.out.items, mask, condition });
    }

    fn deletion(x: *Client, a: Allocator, path: []const u8) ![]const u8 {
        return std.fmt.allocPrint(a, "{{\"delete\":{s}}}", .{try model.str(a, try x.docName(a, path))});
    }

    /// All of the writes happen, or none.
    fn commit(x: *Client, a: Allocator, writes: []const []const u8) !void {
        const url = try std.fmt.allocPrint(a, "{s}/v1/{s}:commit", .{ x.config.firestore, try escaped(a, try x.base(a)) });
        const body = try std.fmt.allocPrint(a, "{{\"writes\":[{s}]}}", .{try std.mem.join(a, ",", writes)});
        const r = try x.call(a, "POST", url, body);
        if (r.status != 200) return error.Refused;
    }

    // ------------------------------------------------------------ upload

    fn pushNotebook(x: *Client, a: Allocator, nb: model.NotebookMeta, created_at: ?i64) !void {
        var f = Fields.init(a);
        const title = model.take(nb.title, 120);
        try f.put("id", nb.id);
        try f.put("title", if (std.mem.trim(u8, title, " \t\r\n").len == 0) @as([]const u8, "Untitled Notebook") else title);
        try f.put("colorHex", model.take(nb.colorHex, 16));
        try f.put("coverStyle", model.coverStyle(nb.coverStyle));
        try f.put("coverIcon", model.coverIcon(nb.coverIcon));
        try f.put("paperTemplate", model.template(nb.paperTemplate));
        try f.put("paperColor", model.paper(nb.paperColor));
        try f.put("createdAt", @max(0, created_at orelse nb.createdAt)); // The rules do not let anyone change it
        try f.put("updatedAt", @max(0, nb.updatedAt));
        try f.put("archived", nb.archived);
        try x.commit(a, &.{try x.write(a, try std.fmt.allocPrint(a, "notebooks/{s}", .{nb.id}), f, .nothing)});
    }

    /// Uploads what was changed here in a note since the last time. A page that was written on elsewhere in the meantime
    /// stays as it is in the cloud, until a sync brings both together. Returns false if there was nothing to upload.
    pub fn push(x: *Client, note_id: []const u8) !bool {
        var arena = std.heap.ArenaAllocator.init(x.gpa);
        defer arena.deinit();
        const a = arena.allocator();
        const s = x.store;
        const note = try s.getNote(a, note_id) orelse return false;
        const versions = try s.versions(a, note_id);
        var record = try s.record(a, note_id);
        if (try ps.isInCloud(a, note, versions, record)) return false;

        const note_path = try std.fmt.allocPrint(a, "notes/{s}", .{note_id});
        const found = try x.getDoc(a, note_path, null);
        if (found == null) {
            record.forgetCloud();
            try s.putRecord(note_id, record);
        }
        var stored: usize = 0;
        var has_all = true;

        for (try ps.toUpload(a, versions, record)) |page_id| {
            var one = std.heap.ArenaAllocator.init(x.gpa);
            defer one.deinit();
            const b = one.allocator();
            const page = s.loadPage(b, note_id, page_id) catch |e| if (e == error.FileNotFound) continue else return e;
            const content = try model.parseContent(b, page.content);
            const payload = try model.encodePayload(b, page.content);
            if (payload.len > 890_000) { // The rules allow no more
                x.say("A page is too large to sync. It stays on this computer.");
                continue;
            }
            const path = try std.fmt.allocPrint(b, "{s}/pages/{s}", .{ note_path, page.id });
            var there = try x.getDoc(b, path, "updatedAt");
            if (there) |d| if (ps.isNews(d.updatedAt(), record.in_cloud.get(page.id))) {
                there = try x.getDoc(b, path, null) orelse return error.ChangedThere;
                const theirs = try model.decodePayload(b, there.?.string("payloadGzipBase64") orelse "");
                if (!try model.hasAllOf(b, page.content, theirs)) {
                    has_all = false;
                    continue;
                }
            };
            var f = Fields.init(b);
            try f.put("id", page.id);
            try f.put("index", std.math.clamp(page.index, 0, 500));
            try f.put("paperTemplate", model.template(page.paperTemplate));
            try f.put("paperColor", model.paper(page.paperColor));
            try f.put("payloadGzipBase64", payload);
            try f.put("strokeCount", @as(i64, @intCast(@min(content.strokes.len, 50000))));
            try f.put("textCount", @as(i64, @intCast(@min(content.texts.len, 10000))));
            try f.put("updatedAt", @max(0, page.updatedAt));
            try x.commit(b, &.{try x.write(b, path, f, if (there) |d| .{ .unchanged_since = d.update_time } else .absent)});
            try s.setUploaded(b, note_id, page.id, page.updatedAt);
            stored += 1;
        }

        // The note comes last, so that a device that finds this version of it also finds these pages, and the deleted ones gone
        const deletions = try ps.deleteInCloud(a, try s.record(a, note_id));
        if (stored == 0 and deletions.len == 0 and record.version != 0 and record.details == note.details()) return false;
        const there = try x.getDoc(a, note_path, null);
        const before = if (there) |d| d.updatedAt() else 0;
        const next = @max(note.updatedAt, before + 1);
        // What was changed later counts. The title from here may be the old one.
        const is_ours = there == null or before == record.version or (note.details() != record.details and note.updatedAt > before);
        var f = Fields.init(a);
        if (is_ours) {
            try f.put("id", note.id);
            try f.put("notebookId", if (note.notebookId) |n| @as(?[]const u8, model.take(n, 120)) else null);
            try f.put("title", model.take(note.title, 160));
            try f.put("paperTemplate", model.template(note.paperTemplate));
            try f.put("paperColor", model.paper(note.paperColor));
            try f.put("aspectRatio", model.ratio(note.aspectRatio));
            try f.put("pageCount", std.math.clamp(note.pageCount, 1, 500));
            try f.put("previewText", model.take(note.previewText, 400));
            try f.put("autoBeautify", note.autoBeautify);
            try f.put("driveFileId", if (note.driveFileId) |n| @as(?[]const u8, model.take(n, 120)) else null);
            try f.put("drivePdfUpdatedAt", note.drivePdfUpdatedAt);
            try f.put("driveSyncStatus", model.driveState(note.driveSyncStatus));
            const created = if (there) |d| d.int("createdAt") orelse note.createdAt else note.createdAt;
            try f.put("createdAt", @max(0, created));
            try f.put("archived", note.archived);
            if (note.singlePageNote) try f.put("singlePageNote", true);
        }
        try f.put("updatedAt", next);
        var writes = std.ArrayList([]const u8).init(a);
        try writes.append(try x.write(a, note_path, f, if (there) |d| .{ .unchanged_since = d.update_time } else .absent));
        for (deletions) |id| try writes.append(try x.deletion(a, try std.fmt.allocPrint(a, "{s}/pages/{s}", .{ note_path, id })));
        try x.commit(a, writes.items);

        s.lock.lock();
        defer s.lock.unlock();
        var done = try s.record(a, note_id);
        try done.setGone(a, deletions);
        if (before == record.version and has_all) {
            done.version = next;
            done.details = note.details();
        }
        try s.putRecord(note_id, done);
        return true;
    }

    // ------------------------------------------------------------ sync

    pub const Count = struct { pulled: usize = 0, pushed: usize = 0 };

    /// Brings what has changed in the cloud here, and what has changed here to the cloud.
    pub fn sync(x: *Client) !Count {
        var arena = std.heap.ArenaAllocator.init(x.gpa);
        defer arena.deinit();
        const a = arena.allocator();
        const s = x.store;
        x.message_len = 0;
        var count = Count{};
        const is_new_here = !s.hasSynced();

        const their_books = try x.list(a, "notebooks", null);
        for (their_books) |d| {
            const at = d.updatedAt();
            const here = findById(try s.copyNotebooks(a), d.id());
            if (here != null and at <= here.?.updatedAt and !is_new_here) continue;
            try s.putNotebook(.{
                .id = d.id(),
                .title = d.string("title") orelse "Untitled",
                .colorHex = d.string("colorHex") orelse "#1E3A8A",
                .coverStyle = d.string("coverStyle") orelse "spine",
                .coverIcon = d.string("coverIcon") orelse "book",
                .paperTemplate = d.string("paperTemplate") orelse "grid",
                .paperColor = d.string("paperColor") orelse "black",
                .createdAt = d.int("createdAt") orelse at,
                .updatedAt = at,
                .archived = d.boolean("archived") orelse false,
            });
            count.pulled += 1;
        }
        for (try s.copyNotebooks(a)) |nb| {
            const there: ?Doc = for (their_books) |d| {
                if (std.mem.eql(u8, d.id(), nb.id)) break d;
            } else null;
            if (there != null and nb.updatedAt <= there.?.updatedAt()) continue;
            try x.pushNotebook(a, nb, if (there) |d| d.int("createdAt") else null);
            count.pushed += 1;
        }

        const their_notes = try x.list(a, "notes", null);
        var left_out: usize = 0;
        for (their_notes, 0..) |d, i| {
            if (x.progress) |p| p(i, their_notes.len);
            if (x.pull(d)) |news| {
                count.pulled += @intFromBool(news);
            } else |e| switch (e) {
                error.ChangedHere => {}, // Being written on at the moment. The next sync brings it.
                error.Offline, error.SignedOut, error.OutOfMemory => return e,
                else => left_out += 1,
            }
        }
        for (try s.copyNotes(a)) |n| {
            const in_cloud = for (their_notes) |d| {
                if (std.mem.eql(u8, d.id(), n.id)) break true;
            } else false;
            if (!in_cloud) {
                var r = try s.record(a, n.id);
                if (r.version != 0 or r.in_cloud.count() > 0) {
                    r.forgetCloud();
                    try s.putRecord(n.id, r);
                }
            }
            if (x.push(n.id)) |sent| {
                count.pushed += @intFromBool(sent);
            } else |e| switch (e) {
                error.ChangedThere => {}, // The next sync brings both together
                error.Offline, error.SignedOut, error.OutOfMemory => return e,
                else => left_out += 1,
            }
        }
        if (left_out > 0) return error.Incomplete;
        try s.setSynced();
        return count;
    }

    fn findById(books: []const model.NotebookMeta, id: []const u8) ?model.NotebookMeta {
        for (books) |b| if (std.mem.eql(u8, b.id, id)) return b;
        return null;
    }

    fn pull(x: *Client, d: Doc) !bool {
        var arena = std.heap.ArenaAllocator.init(x.gpa);
        defer arena.deinit();
        const a = arena.allocator();
        const s = x.store;
        const id = d.id();
        const at = d.updatedAt();
        const record = try s.record(a, id);
        if (try s.getNote(a, id) != null and record.version == at) return false;
        const note = model.NoteMeta{
            .id = id,
            .notebookId = d.string("notebookId"),
            .title = d.string("title") orelse "Untitled Note",
            .paperTemplate = d.string("paperTemplate") orelse "grid",
            .paperColor = d.string("paperColor") orelse "black",
            .aspectRatio = d.string("aspectRatio") orelse "a4",
            .pageCount = d.int("pageCount") orelse 1,
            .previewText = d.string("previewText") orelse "",
            .autoBeautify = d.boolean("autoBeautify") orelse true,
            .singlePageNote = d.boolean("singlePageNote") orelse false,
            .driveFileId = d.string("driveFileId"),
            .drivePdfUpdatedAt = d.int("drivePdfUpdatedAt"),
            .driveSyncStatus = d.string("driveSyncStatus") orelse "idle",
            .createdAt = d.int("createdAt") orelse at,
            .updatedAt = at,
            .archived = d.boolean("archived") orelse false,
        };
        const pages_path = try std.fmt.allocPrint(a, "notes/{s}/pages", .{id});
        var cloud = ps.Versions{};
        for (try x.list(a, pages_path, "updatedAt")) |p| try cloud.put(a, p.id(), p.updatedAt());
        const local = try s.versions(a, id);
        const plan = try ps.pull(a, local, cloud, record);

        // A few at a time, because a page can be almost a megabyte
        var from: usize = 0;
        while (from < plan.save.count()) : (from += 6) {
            var some = std.heap.ArenaAllocator.init(x.gpa);
            defer some.deinit();
            const b = some.allocator();
            const ids = plan.save.keys()[from..@min(from + 6, plan.save.count())];
            var paths: [6][]const u8 = undefined;
            for (ids, 0..) |p, i| paths[i] = try std.fmt.allocPrint(b, "{s}/{s}", .{ pages_path, p });
            for (try x.getMany(b, paths[0..ids.len])) |p| {
                const content = try model.decodePayload(b, p.string("payloadGzipBase64") orelse "");
                const parsed = try model.parseContent(b, content); // Never store what cannot be shown
                const page = model.Page{
                    .id = p.id(),
                    .index = p.int("index") orelse 0,
                    .paperTemplate = p.string("paperTemplate") orelse note.paperTemplate,
                    .paperColor = p.string("paperColor") orelse note.paperColor,
                    .aspectRatio = parsed.aspectRatio,
                    .updatedAt = p.updatedAt(),
                    .content = content,
                };
                try s.savePulledPage(b, id, page, plan.both.contains(page.id), local.get(page.id));
                if (cloud.getPtr(page.id)) |v| v.* = page.updatedAt;
            }
        }
        try s.finishPull(a, note, plan, local, cloud);
        return true;
    }
};

fn text(v: Value, key: []const u8) []const u8 {
    if (v != .object) return "";
    const f = v.object.get(key) orelse return "";
    return if (f == .string) f.string else "";
}

fn errorText(v: Value) []const u8 {
    if (v != .object) return "The cloud gave no reason.";
    const e = v.object.get("error") orelse return "The cloud gave no reason.";
    return if (e == .string) e.string else text(e, "message");
}

fn friendly(code: []const u8) []const u8 {
    const known = [_][2][]const u8{
        .{ "INVALID_LOGIN_CREDENTIALS", "That email and password do not match. If you use Google on the tablet, set a password first." },
        .{ "INVALID_PASSWORD", "That password is not right." },
        .{ "EMAIL_NOT_FOUND", "There is no account with that email." },
        .{ "INVALID_EMAIL", "That is not an email address." },
        .{ "MISSING_PASSWORD", "Type your password." },
        .{ "MISSING_EMAIL", "Type your email." },
        .{ "EMAIL_EXISTS", "There is already an account with that email. Sign in instead." },
        .{ "WEAK_PASSWORD", "The password needs at least 6 characters." },
        .{ "TOO_MANY_ATTEMPTS", "Too many attempts. Wait a little and try again." },
        .{ "USER_DISABLED", "This account is disabled." },
        .{ "TOKEN_EXPIRED", "Please sign in again." },
        .{ "INVALID_REFRESH_TOKEN", "Please sign in again." },
    };
    for (known) |k| if (std.mem.startsWith(u8, code, k[0])) return k[1];
    return code;
}

// ---------------------------------------------------------------- the account on disk

/// Windows encrypts the file for this user of this computer.
pub fn saveAccount(a: Allocator, dir: std.fs.Dir, acc: ?Account) !void {
    const account = acc orelse {
        dir.deleteFile("account.bin") catch {};
        return;
    };
    const json = try std.json.stringifyAlloc(a, account, .{});
    var in = w.c.DATA_BLOB{ .cbData = @intCast(json.len), .pbData = @constCast(json.ptr) };
    var out: w.c.DATA_BLOB = undefined;
    if (w.c.CryptProtectData(&in, null, null, null, null, w.c.CRYPTPROTECT_UI_FORBIDDEN, &out) == 0) return error.WindowsRefused;
    defer _ = w.c.LocalFree(out.pbData);
    try dir.writeFile(.{ .sub_path = "account.bin", .data = out.pbData[0..out.cbData] });
}

pub fn loadAccount(a: Allocator, dir: std.fs.Dir) ?Account {
    const sealed = dir.readFileAlloc(a, "account.bin", 1 << 20) catch return null;
    var in = w.c.DATA_BLOB{ .cbData = @intCast(sealed.len), .pbData = sealed.ptr };
    var out: w.c.DATA_BLOB = undefined;
    if (w.c.CryptUnprotectData(&in, null, null, null, null, w.c.CRYPTPROTECT_UI_FORBIDDEN, &out) == 0) return null;
    defer _ = w.c.LocalFree(out.pbData);
    return std.json.parseFromSliceLeaky(Account, a, out.pbData[0..out.cbData], .{ .ignore_unknown_fields = true, .allocate = .alloc_always }) catch null;
}
