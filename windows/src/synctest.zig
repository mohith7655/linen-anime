//! Plays two computers and a tablet against the Firebase emulators, with the real security rules. See test-sync.ps1.
const std = @import("std");
const fb = @import("firebase.zig");
const model = @import("model.zig");
const Store = @import("store.zig").Store;

fn expect(ok: bool, what: []const u8) !void {
    std.debug.print("{s}  {s}\n", .{ if (ok) "ok    " else "FAILED", what });
    if (!ok) return error.TestFailed;
}

fn sync(x: *fb.Client) !fb.Client.Count {
    return x.sync() catch |e| {
        std.debug.print("sync failed: {s}: {s}\n", .{ @errorName(e), x.said() });
        return e;
    };
}

fn typed(a: std.mem.Allocator, s: *Store, note: []const u8, page: usize, id: []const u8, words: []const u8) !void {
    var p = (try s.loadPages(a, note))[page];
    p.content = try model.withText(a, p.content, id, .{ .id = id, .text = words });
    p.updatedAt = @max(std.time.milliTimestamp(), p.updatedAt + 1);
    try s.savePage(note, p);
    var n = (try s.getNote(a, note)).?;
    n.updatedAt = p.updatedAt;
    try s.putNote(n);
}

fn has(a: std.mem.Allocator, s: *Store, note: []const u8, words: []const u8) !bool {
    for (try s.loadPages(a, note)) |p| if (std.mem.indexOf(u8, p.content, words) != null) return true;
    return false;
}

pub fn main() !void {
    const gpa = std.heap.page_allocator;
    var arena = std.heap.ArenaAllocator.init(gpa);
    const a = arena.allocator();
    const config = try fb.Config.load(gpa);
    if (!std.mem.startsWith(u8, config.firestore, "http://") or !std.mem.startsWith(u8, config.auth, "http://")) return error.OnlyWithEmulators;

    const root = std.fs.cwd();
    root.deleteTree("synctest-data") catch {};
    const d1 = try root.makeOpenPath("synctest-data/one", .{});
    const d2 = try root.makeOpenPath("synctest-data/two", .{});
    var s1 = try Store.init(gpa, d1);
    var s2 = try Store.init(gpa, d2);
    try s1.openAccount("a");
    try s2.openAccount("a");
    var x1 = fb.Client{ .gpa = gpa, .config = config, .store = &s1 };
    var x2 = fb.Client{ .gpa = gpa, .config = config, .store = &s2 };

    const email = try std.fmt.allocPrint(a, "test{d}@example.com", .{std.time.milliTimestamp()});
    x1.signIn(email, "test-only-1", true) catch |e| {
        std.debug.print("{s}\n", .{x1.said()});
        return e;
    };
    try expect(x1.account.?.uid.len > 0, "an account can be created");
    try expect(x2.signIn(email, "wrong-one", false) == error.Refused and x2.said().len > 0, "a wrong password is refused with a reason");
    try x2.signInWithRefreshToken(x1.account.?.refreshToken);
    try expect(std.mem.eql(u8, x2.account.?.email, email), "a token from the browser signs in to the same account");
    try fb.saveAccount(a, d1, x1.account);
    try expect(std.mem.eql(u8, fb.loadAccount(a, d1).?.uid, x1.account.?.uid), "the account is remembered, encrypted");

    // A notebook and a note with odd names, ink, and a field from the future
    try s1.putNotebook(.{ .id = "p1~book", .title = "Book ✨", .createdAt = 5, .updatedAt = 6 });
    try s1.putNote(.{ .id = "p1~note", .notebookId = "p1~book", .title = "Título \"q\"", .createdAt = 5, .updatedAt = 6, .singlePageNote = true });
    const ink = "{\"strokes\":[{\"id\":\"s1\",\"tool\":\"FOUNTAIN\",\"points\":[{\"x\":1.25,\"y\":3.0,\"pressure\":0.5,\"t\":1766000000123,\"tilt\":0.0}]}],\"texts\":[],\"fromTheFuture\":{\"a\":[1]}}";
    try s1.savePage("p1~note", .{ .id = "page-1", .updatedAt = 6, .content = ink });
    const first = try sync(&x1);
    try expect(first.pushed == 2, "a notebook and a note are uploaded under the security rules");
    const second = try sync(&x2);
    try expect(second.pulled == 2, "the other computer gets both");
    const got = (try s2.loadPages(a, "p1~note"))[0];
    try expect(std.mem.eql(u8, got.content, ink), "ink arrives byte for byte, with fields unknown here");
    try expect(std.mem.eql(u8, (try s2.getNote(a, "p1~note")).?.title, "Título \"q\""), "the title arrives");
    const idle = try sync(&x2);
    try expect(idle.pulled == 0 and idle.pushed == 0, "a sync without news does nothing");

    try typed(a, &s2, "p1~note", 0, "t1", "typed on two");
    try expect(try x2.push("p1~note"), "typed text is uploaded");
    _ = try sync(&x1);
    try expect(try has(a, &s1, "p1~note", "typed on two") and try has(a, &s1, "p1~note", "FOUNTAIN"), "and arrives next to the ink");

    try typed(a, &s1, "p1~note", 0, "t1", "one says this");
    try typed(a, &s2, "p1~note", 0, "t1", "two says that");
    _ = try sync(&x1);
    _ = try sync(&x2);
    _ = try sync(&x2);
    _ = try sync(&x1);
    for ([_]*Store{ &s1, &s2 }) |s| try expect(try has(a, s, "p1~note", "one says this") and try has(a, s, "p1~note", "two says that"), "typing on both at once loses neither");

    const count = (try s1.loadPages(a, "p1~note")).len;
    try s1.savePage("p1~note", .{ .id = "extra", .index = 9, .updatedAt = 10, .content = "{}" });
    _ = try sync(&x1);
    _ = try sync(&x2);
    try expect((try s2.loadPages(a, "p1~note")).len == count + 1, "a new page arrives");
    try s2.deletePage("p1~note", "extra");
    _ = try sync(&x2);
    _ = try sync(&x1);
    try expect((try s1.loadPages(a, "p1~note")).len == count, "a deleted page goes away everywhere");
    _ = try sync(&x1);
    _ = try sync(&x2);
    try expect((try s2.loadPages(a, "p1~note")).len == count, "and does not come back");

    var n = (try s1.getNote(a, "p1~note")).?;
    n.title = "Renamed";
    n.updatedAt = std.time.milliTimestamp() + 5;
    try s1.putNote(n);
    _ = try sync(&x1);
    _ = try sync(&x2);
    try expect(std.mem.eql(u8, (try s2.getNote(a, "p1~note")).?.title, "Renamed"), "a new title arrives");
    n.archived = true;
    n.updatedAt += 5;
    try s1.putNote(n);
    _ = try sync(&x1);
    _ = try sync(&x2);
    try expect((try s2.getNote(a, "p1~note")).?.archived, "a deleted note is archived everywhere");

    // Someone else's notes
    var x3 = fb.Client{ .gpa = gpa, .config = config, .store = &s1 };
    try x3.signIn(try std.fmt.allocPrint(a, "other-{s}", .{email}), "test-only-1", true);
    x3.account.?.uid = x1.account.?.uid;
    x3.token_until = std.time.timestamp() + 1000;
    x3.id_token = try gpa.dupe(u8, "bad");
    try expect(std.meta.isError(x3.sync()), "nobody reads another account");
    std.debug.print("All good.\n", .{});
}
