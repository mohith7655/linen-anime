//! HTTPS through WinHTTP, which brings the certificates and the proxy settings of Windows.
const std = @import("std");
const w = @import("win.zig");
const c = w.c;
const Allocator = std.mem.Allocator;

pub const Response = struct { status: u32, body: []const u8 };

const Handle = struct {
    h: *anyopaque,
    fn of(h: ?*anyopaque) !Handle {
        return .{ .h = h orelse return error.Offline };
    }
    fn close(x: Handle) void {
        _ = c.WinHttpCloseHandle(x.h);
    }
};

/// Connections stay open between requests, which makes a sync of many pages several times as fast.
var session: ?*anyopaque = null;
var connections: std.StringHashMapUnmanaged(*anyopaque) = .{};
var guard: std.Thread.Mutex = .{};

fn connect(host: []const u8, port: u16) !*anyopaque {
    guard.lock();
    defer guard.unlock();
    const a = std.heap.page_allocator;
    if (session == null) {
        session = (try Handle.of(c.WinHttpOpen(w.L("LinenAnime/1.0"), c.WINHTTP_ACCESS_TYPE_AUTOMATIC_PROXY, null, null, 0))).h;
        _ = c.WinHttpSetTimeouts(session, 10_000, 10_000, 30_000, 60_000);
        var on: c.DWORD = 3; // gzip and deflate
        _ = c.WinHttpSetOption(session, 118, &on, 4);
    }
    var buf: [300]u8 = undefined;
    const key = try std.fmt.bufPrint(&buf, "{s}:{d}", .{ host, port });
    if (connections.get(key)) |h| return h;
    const wide = try std.unicode.utf8ToUtf16LeAllocZ(a, host);
    const h = (try Handle.of(c.WinHttpConnect(session, wide.ptr, port, 0))).h;
    try connections.put(a, try a.dupe(u8, key), h);
    return h;
}

pub fn request(a: Allocator, method: []const u8, url: []const u8, bearer: ?[]const u8, content_type: ?[]const u8, body: []const u8) !Response {
    const uri = try std.Uri.parse(url);
    const secure = std.mem.eql(u8, uri.scheme, "https");
    const host = try uri.host.?.toRawMaybeAlloc(a);
    const start = std.mem.indexOfPos(u8, url, uri.scheme.len + 3, "/") orelse url.len;
    const path = try std.unicode.utf8ToUtf16LeAllocZ(a, if (start < url.len) url[start..] else "/");
    const verb = try std.unicode.utf8ToUtf16LeAllocZ(a, method);
    const conn = try connect(host, uri.port orelse if (secure) 443 else 80);
    const req = try Handle.of(c.WinHttpOpenRequest(conn, verb.ptr, path.ptr, null, null, null, if (secure) c.WINHTTP_FLAG_SECURE else 0));
    defer req.close();

    var head = std.ArrayList(u8).init(a);
    if (bearer) |b| try head.writer().print("Authorization: Bearer {s}\r\n", .{b});
    if (content_type) |t| try head.writer().print("Content-Type: {s}\r\n", .{t});
    if (head.items.len > 0) {
        const wide = try std.unicode.utf8ToUtf16LeAllocZ(a, head.items);
        if (c.WinHttpAddRequestHeaders(req.h, wide.ptr, @intCast(wide.len), c.WINHTTP_ADDREQ_FLAG_ADD) == 0) return error.Offline;
    }
    if (c.WinHttpSendRequest(req.h, null, 0, @constCast(body.ptr), @intCast(body.len), @intCast(body.len), 0) == 0) return error.Offline;
    if (c.WinHttpReceiveResponse(req.h, null) == 0) return error.Offline;

    var status: c.DWORD = 0;
    var size: c.DWORD = 4;
    _ = c.WinHttpQueryHeaders(req.h, c.WINHTTP_QUERY_STATUS_CODE | c.WINHTTP_QUERY_FLAG_NUMBER, null, &status, &size, null);
    var out = std.ArrayList(u8).init(a);
    while (true) {
        try out.ensureUnusedCapacity(64 << 10);
        const room = out.unusedCapacitySlice();
        var got: c.DWORD = 0;
        if (c.WinHttpReadData(req.h, room.ptr, @intCast(@min(room.len, 1 << 20)), &got) == 0) return error.Offline;
        if (got == 0) break;
        out.items.len += got;
    }
    return .{ .status = status, .body = out.items };
}
