//! Sign-in with Google. Google allows that only in a real browser, so a page on this computer does it there and hands the
//! result back. Only that page knows the address to answer to, and it works once.
const std = @import("std");
const w = @import("win.zig");
const Config = @import("firebase.zig").Config;

pub const Attempt = struct {
    server: std.net.Server,
    state: [32]u8,
    config: Config,
    cancelled: std.atomic.Value(bool) = .init(false),

    pub fn start(config: Config) !Attempt {
        const address = std.net.Address.initIp4(.{ 127, 0, 0, 1 }, 0);
        var secret: [16]u8 = undefined;
        std.crypto.random.bytes(&secret);
        return .{ .server = try address.listen(.{}), .state = std.fmt.bytesToHex(secret, .lower), .config = config };
    }

    pub fn openBrowser(t: *Attempt) !void {
        var buf: [100]u8 = undefined;
        // Firebase knows this computer by the name "localhost" and not by its number
        open(try std.fmt.bufPrint(&buf, "http://localhost:{d}/{s}", .{ t.server.listen_address.getPort(), t.state }));
    }

    /// Waits for the browser, up to ten minutes. Returns the refresh token.
    pub fn wait(t: *Attempt, a: std.mem.Allocator) ![]const u8 {
        defer t.server.deinit();
        const until = std.time.timestamp() + 600;
        while (std.time.timestamp() < until and !t.cancelled.load(.monotonic)) {
            var fds = [_]std.posix.pollfd{.{ .fd = t.server.stream.handle, .events = std.posix.POLL.IN, .revents = 0 }};
            if (try std.posix.poll(&fds, 500) == 0) continue;
            const conn = t.server.accept() catch continue;
            defer conn.stream.close();
            if (t.answer(a, conn.stream) catch null) |token| return token;
        }
        return error.Cancelled;
    }

    fn answer(t: *Attempt, a: std.mem.Allocator, s: std.net.Stream) !?[]const u8 {
        // A browser can open a connection and say nothing
        const limit: u32 = 3000;
        _ = w.c.setsockopt(@intFromPtr(s.handle), w.c.SOL_SOCKET, w.c.SO_RCVTIMEO, @ptrCast(&limit), 4);
        var buf: [32 << 10]u8 = undefined;
        var n: usize = 0;
        const head_end = while (n < buf.len) {
            const got = try s.read(buf[n..]);
            if (got == 0) return null;
            n += got;
            if (std.mem.indexOf(u8, buf[0..n], "\r\n\r\n")) |i| break i + 4;
        } else return null;
        const head = buf[0..head_end];
        var line = std.mem.tokenizeScalar(u8, head, ' ');
        const method = line.next() orelse return null;
        const path = line.next() orelse return null;

        if (std.mem.eql(u8, method, "GET") and std.mem.eql(u8, path[1..], &t.state)) {
            var html: []const u8 = @embedFile("signin.html");
            html = try std.mem.replaceOwned(u8, a, html, "@KEY@", t.config.key);
            html = try std.mem.replaceOwned(u8, a, html, "@PROJECT@", t.config.project);
            html = try std.mem.replaceOwned(u8, a, html, "@STATE@", &t.state);
            try reply(s, "200 OK", html);
            return null;
        }
        if (!std.mem.eql(u8, method, "POST") or !std.mem.startsWith(u8, path, "/done/") or !std.mem.eql(u8, path[6..], &t.state)) {
            try reply(s, "404 Not Found", "");
            return null;
        }
        const len = for_len: {
            var lines = std.mem.splitSequence(u8, head, "\r\n");
            while (lines.next()) |l| if (std.ascii.startsWithIgnoreCase(l, "content-length:")) break :for_len try std.fmt.parseInt(usize, std.mem.trim(u8, l[15..], " "), 10);
            return null;
        };
        if (len == 0 or len > buf.len - head_end) return null;
        while (n < head_end + len) {
            const got = try s.read(buf[n..]);
            if (got == 0) return null;
            n += got;
        }
        try reply(s, "200 OK", "ok");
        return try a.dupe(u8, buf[head_end .. head_end + len]);
    }

    fn reply(s: std.net.Stream, status: []const u8, body: []const u8) !void {
        try s.writer().print("HTTP/1.1 {s}\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: {d}\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n", .{ status, body.len });
        try s.writeAll(body);
    }
};

/// Opens an address in the browser of the user.
pub fn open(url: []const u8) void {
    var wide: [400]u16 = undefined;
    const n = std.unicode.utf8ToUtf16Le(&wide, url) catch return;
    wide[n] = 0;
    _ = w.c.ShellExecuteW(null, w.L("open"), &wide, null, null, w.c.SW_SHOWNORMAL);
}
