//! The notes on this computer. Every account has a folder of its own, so the notes of one never end up in another.
//! Everything works without internet; the sync brings both sides together later.
const std = @import("std");
const model = @import("model.zig");
const ps = @import("pagesync.zig");
const Allocator = std.mem.Allocator;
const NoteMeta = model.NoteMeta;
const NotebookMeta = model.NotebookMeta;
const Page = model.Page;

const PageHead = struct {
    id: []const u8,
    index: i64 = 0,
    paperTemplate: []const u8 = "grid",
    paperColor: []const u8 = "black",
    aspectRatio: ?[]const u8 = null,
    updatedAt: i64 = 0,
};

/// A sync record as it is stored.
const StoredRecord = struct {
    deleted: std.json.ArrayHashMap(i64) = .{},
    in_cloud: std.json.ArrayHashMap(i64) = .{},
    gone: std.json.ArrayHashMap(i64) = .{},
    version: i64 = 0,
    details: u64 = 0,
};

const max_file = 256 << 20;

pub const Store = struct {
    gpa: Allocator,
    root: std.fs.Dir,
    dir: std.fs.Dir,
    lock: std.Thread.Mutex.Recursive = .init,
    /// Names, titles and previews. A changed one leaves its old text behind until the account is closed, which is little.
    strings: std.heap.ArenaAllocator,
    notes: std.ArrayListUnmanaged(NoteMeta) = .{},
    notebooks: std.ArrayListUnmanaged(NotebookMeta) = .{},
    /// The versions of the pages of each note, so that a sync does not have to open every file.
    known: std.StringHashMapUnmanaged(ps.Versions) = .{},
    /// A text of this note is being typed. A pull waits until that is done.
    typing_in: ?[]const u8 = null,
    /// Counts up with every change, so that the window knows when to look again.
    revision: std.atomic.Value(u32) = .init(1),

    pub fn init(gpa: Allocator, root: std.fs.Dir) !Store {
        return .{ .gpa = gpa, .root = root, .dir = undefined, .strings = .init(gpa) };
    }

    pub fn openAccount(s: *Store, name: []const u8) !void {
        s.lock.lock();
        defer s.lock.unlock();
        s.notes = .{};
        s.notebooks = .{};
        s.known = .{};
        s.typing_in = null;
        _ = s.strings.reset(.free_all);
        var buf: [200]u8 = undefined;
        s.dir = try s.root.makeOpenPath(fileName(&buf, name), .{ .iterate = true });
        try s.dir.makePath("pages");
        try s.loadList(NotebookMeta, "notebooks.json", &s.notebooks);
        try s.loadList(NoteMeta, "notes.json", &s.notes);
        s.changed();
    }

    fn changed(s: *Store) void {
        _ = s.revision.fetchAdd(1, .monotonic);
    }

    fn loadList(s: *Store, T: type, file: []const u8, into: *std.ArrayListUnmanaged(T)) !void {
        const a = s.strings.allocator();
        const text = s.dir.readFileAlloc(a, file, max_file) catch |e| return if (e == error.FileNotFound) {} else e;
        const list = std.json.parseFromSliceLeaky([]T, a, text, .{ .ignore_unknown_fields = true }) catch {
            // Never write over a list that cannot be read
            var buf: [80]u8 = undefined;
            try s.dir.rename(file, try std.fmt.bufPrint(&buf, "{s}.unreadable-{d}", .{ file, std.time.milliTimestamp() }));
            return;
        };
        try into.appendSlice(a, list);
    }

    fn write(s: *Store, path: []const u8, parts: []const []const u8) !void {
        var f = try s.dir.atomicFile(path, .{ .make_path = true });
        defer f.deinit();
        for (parts) |p| try f.file.writeAll(p);
        try f.finish();
    }

    fn writeJson(s: *Store, path: []const u8, value: anytype) !void {
        const text = try std.json.stringifyAlloc(s.gpa, value, .{});
        defer s.gpa.free(text);
        try s.write(path, &.{text});
    }

    // -------------------------------------------------------- lists

    pub fn copyNotes(s: *Store, a: Allocator) ![]NoteMeta {
        s.lock.lock();
        defer s.lock.unlock();
        const out = try a.alloc(NoteMeta, s.notes.items.len);
        for (out, s.notes.items) |*o, n| o.* = try model.dupe(a, n);
        return out;
    }

    pub fn copyNotebooks(s: *Store, a: Allocator) ![]NotebookMeta {
        s.lock.lock();
        defer s.lock.unlock();
        const out = try a.alloc(NotebookMeta, s.notebooks.items.len);
        for (out, s.notebooks.items) |*o, n| o.* = try model.dupe(a, n);
        return out;
    }

    pub fn getNote(s: *Store, a: Allocator, id: []const u8) !?NoteMeta {
        s.lock.lock();
        defer s.lock.unlock();
        for (s.notes.items) |n| if (std.mem.eql(u8, n.id, id)) return try model.dupe(a, n);
        return null;
    }

    fn upsert(s: *Store, T: type, list: *std.ArrayListUnmanaged(T), file: []const u8, item: T) !void {
        s.lock.lock();
        defer s.lock.unlock();
        const a = s.strings.allocator();
        const own = try model.dupe(a, item);
        for (list.items) |*x| {
            if (std.mem.eql(u8, x.id, item.id)) {
                x.* = own;
                break;
            }
        } else try list.insert(a, 0, own);
        try s.writeJson(file, list.items);
        s.changed();
    }

    pub fn putNote(s: *Store, n: NoteMeta) !void {
        return s.upsert(NoteMeta, &s.notes, "notes.json", n);
    }
    pub fn putNotebook(s: *Store, n: NotebookMeta) !void {
        return s.upsert(NotebookMeta, &s.notebooks, "notebooks.json", n);
    }

    // -------------------------------------------------------- pages

    pub fn loadPage(s: *Store, a: Allocator, note: []const u8, page: []const u8) !Page {
        s.lock.lock();
        defer s.lock.unlock();
        var buf: [600]u8 = undefined;
        return s.readPage(a, pagePath(&buf, note, page, ".page"));
    }

    fn readPage(s: *Store, a: Allocator, path: []const u8) !Page {
        const text = try s.dir.readFileAlloc(a, path, max_file);
        const end = std.mem.indexOfScalar(u8, text, '\n') orelse return error.BadPage;
        const h = try std.json.parseFromSliceLeaky(PageHead, a, text[0..end], .{ .ignore_unknown_fields = true });
        return .{
            .id = h.id,
            .index = h.index,
            .paperTemplate = h.paperTemplate,
            .paperColor = h.paperColor,
            .aspectRatio = h.aspectRatio,
            .updatedAt = h.updatedAt,
            .content = text[end + 1 ..],
        };
    }

    /// The pages in their order.
    pub fn loadPages(s: *Store, a: Allocator, note: []const u8) ![]Page {
        s.lock.lock();
        defer s.lock.unlock();
        var out = std.ArrayList(Page).init(a);
        const v = try s.versionsLocked(note);
        for (v.keys()) |id| {
            var buf: [600]u8 = undefined;
            try out.append(try s.readPage(a, pagePath(&buf, note, id, ".page")));
        }
        std.mem.sort(Page, out.items, {}, struct {
            fn less(_: void, x: Page, y: Page) bool {
                return if (x.index != y.index) x.index < y.index else x.updatedAt < y.updatedAt;
            }
        }.less);
        return out.toOwnedSlice();
    }

    pub fn savePage(s: *Store, note: []const u8, p: Page) !void {
        s.lock.lock();
        defer s.lock.unlock();
        const head = try std.json.stringifyAlloc(s.gpa, PageHead{
            .id = p.id,
            .index = p.index,
            .paperTemplate = p.paperTemplate,
            .paperColor = p.paperColor,
            .aspectRatio = p.aspectRatio,
            .updatedAt = p.updatedAt,
        }, .{});
        defer s.gpa.free(head);
        const v = try s.versionsLocked(note);
        var buf: [600]u8 = undefined;
        try s.write(pagePath(&buf, note, p.id, ".page"), &.{ head, "\n", p.content });
        const a = s.strings.allocator();
        if (v.getPtr(p.id)) |at| at.* = p.updatedAt else try v.put(a, try a.dupe(u8, p.id), p.updatedAt);
        s.changed();
    }

    fn removePageFile(s: *Store, note: []const u8, page: []const u8) !void {
        const v = try s.versionsLocked(note);
        var buf: [600]u8 = undefined;
        s.dir.deleteFile(pagePath(&buf, note, page, ".page")) catch |e| if (e != error.FileNotFound) return e;
        _ = v.orderedRemove(page);
        s.changed();
    }

    /// Remembers the deletion as well, for the cloud and so that no pull brings the page back.
    pub fn deletePage(s: *Store, note: []const u8, page: []const u8) !void {
        s.lock.lock();
        defer s.lock.unlock();
        var arena = std.heap.ArenaAllocator.init(s.gpa);
        defer arena.deinit();
        const a = arena.allocator();
        var r = try s.record(a, note);
        try r.deleted.put(a, page, std.time.milliTimestamp());
        _ = r.gone.orderedRemove(page);
        try s.putRecord(note, r);
        try s.removePageFile(note, page);
    }

    pub fn versions(s: *Store, a: Allocator, note: []const u8) !ps.Versions {
        s.lock.lock();
        defer s.lock.unlock();
        var out = ps.Versions{};
        const v = try s.versionsLocked(note);
        for (v.keys(), v.values()) |k, at| try out.put(a, try a.dupe(u8, k), at);
        return out;
    }

    fn versionsLocked(s: *Store, note: []const u8) !*ps.Versions {
        if (s.known.getPtr(note)) |v| return v;
        const a = s.strings.allocator();
        var v = ps.Versions{};
        var buf: [600]u8 = undefined;
        const path = pagePath(&buf, note, "", "");
        if (s.dir.openDir(path, .{ .iterate = true })) |d| {
            var dir = d;
            defer dir.close();
            var it = dir.iterate();
            while (try it.next()) |e| {
                if (!std.mem.endsWith(u8, e.name, ".page")) continue;
                var f = try dir.openFile(e.name, .{});
                defer f.close();
                var head: [2048]u8 = undefined;
                const n = try f.readAll(&head);
                const end = std.mem.indexOfScalar(u8, head[0..n], '\n') orelse continue;
                const h = std.json.parseFromSliceLeaky(PageHead, a, head[0..end], .{ .ignore_unknown_fields = true, .allocate = .alloc_always }) catch continue;
                try v.put(a, h.id, h.updatedAt);
            }
        } else |e| if (e != error.FileNotFound) return e;
        try s.known.put(a, try a.dupe(u8, note), v);
        return s.known.getPtr(note).?;
    }

    // -------------------------------------------------------- what is in the cloud

    pub fn record(s: *Store, a: Allocator, note: []const u8) !ps.Record {
        s.lock.lock();
        defer s.lock.unlock();
        var buf: [600]u8 = undefined;
        const text = s.dir.readFileAlloc(a, pagePath(&buf, note, "", "/sync.json"), max_file) catch |e| return if (e == error.FileNotFound) .{} else e;
        const r = try std.json.parseFromSliceLeaky(StoredRecord, a, text, .{ .ignore_unknown_fields = true });
        return .{ .deleted = r.deleted.map, .in_cloud = r.in_cloud.map, .gone = r.gone.map, .version = r.version, .details = r.details };
    }

    pub fn putRecord(s: *Store, note: []const u8, r: ps.Record) !void {
        s.lock.lock();
        defer s.lock.unlock();
        var buf: [600]u8 = undefined;
        try s.writeJson(pagePath(&buf, note, "", "/sync.json"), StoredRecord{
            .deleted = .{ .map = r.deleted },
            .in_cloud = .{ .map = r.in_cloud },
            .gone = .{ .map = r.gone },
            .version = r.version,
            .details = r.details,
        });
    }

    /// The server has confirmed this copy of a page.
    pub fn setUploaded(s: *Store, a: Allocator, note: []const u8, page: []const u8, updated_at: i64) !void {
        s.lock.lock();
        defer s.lock.unlock();
        var r = try s.record(a, note);
        try r.in_cloud.put(a, page, updated_at);
        try s.putRecord(note, r);
    }

    /// Stores a page from the cloud. `before` is the version that was here when the pull was planned. If it was written on
    /// since, this fails and the next sync looks again. If it was changed here and elsewhere, both stay, next to each other.
    pub fn savePulledPage(s: *Store, a: Allocator, note: []const u8, p: Page, both: bool, before: ?i64) !void {
        s.lock.lock();
        defer s.lock.unlock();
        if (s.typing_in) |t| if (std.mem.eql(u8, t, note)) return error.ChangedHere;
        if ((try s.versionsLocked(note)).get(p.id) != before) return error.ChangedHere;
        if ((try s.record(a, note)).isDeleted(p.id, p.updatedAt)) return;
        if (both) {
            var here = try s.loadPage(a, note, p.id);
            const has_ours = try model.hasAllOf(a, p.content, here.content);
            const has_theirs = try model.hasAllOf(a, here.content, p.content);
            if (has_theirs and (!has_ours or here.updatedAt > p.updatedAt)) return s.setUploaded(a, note, p.id, p.updatedAt);
            if (!has_ours) {
                // The same id each time, in case this does not get to the end and has to be done again
                here.id = try model.namedId(a, try std.fmt.allocPrint(a, "{s} {d}", .{ here.id, here.updatedAt }));
                try s.savePage(note, here);
            }
        }
        try s.savePage(note, p);
        try s.setUploaded(a, note, p.id, p.updatedAt);
    }

    /// Ends a pull after its pages were stored.
    pub fn finishPull(s: *Store, a: Allocator, note: NoteMeta, plan: ps.Pull, planned: ps.Versions, in_cloud: ps.Versions) !void {
        s.lock.lock();
        defer s.lock.unlock();
        if (s.typing_in) |t| if (std.mem.eql(u8, t, note.id)) return error.ChangedHere;
        for (plan.remove) |id| {
            if ((try s.versionsLocked(note.id)).get(id) == planned.get(id)) try s.removePageFile(note.id, id);
        }
        const here = try s.getNote(a, note.id);
        const before = try s.record(a, note.id);
        var after = before;
        after.in_cloud = in_cloud;
        after.gone = .{};
        for (before.deleted.keys()) |id| if (!plan.delete_again.contains(id)) try after.gone.put(a, id, 1);
        after.version = note.updatedAt;
        after.details = note.details();
        try s.putRecord(note.id, after);
        // Whoever changed the title last is right. A note also comes back if someone wrote in it after it was deleted elsewhere.
        const local = try s.versions(a, note.id);
        var merged = note;
        if (here) |h| if (before.version != 0 and h.updatedAt > note.updatedAt) {
            if (before.details != h.details() or (note.archived and (try ps.toUpload(a, local, after)).len > 0)) merged = h;
            merged.driveFileId = h.driveFileId orelse note.driveFileId;
            merged.updatedAt = h.updatedAt;
        };
        merged.pageCount = @intCast(@max(1, local.count()));
        try s.putNote(merged);
    }

    pub fn hasSynced(s: *Store) bool {
        s.lock.lock();
        defer s.lock.unlock();
        s.dir.access("synced", .{}) catch return false;
        return true;
    }
    pub fn setSynced(s: *Store) !void {
        s.lock.lock();
        defer s.lock.unlock();
        try s.write("synced", &.{""});
    }

    /// Takes over the notes that were made before signing in. They stay in the guest folder until that has worked.
    pub fn adoptGuest(s: *Store) !void {
        s.lock.lock();
        defer s.lock.unlock();
        var arena = std.heap.ArenaAllocator.init(s.gpa);
        defer arena.deinit();
        const a = arena.allocator();
        s.root.access("guest/notes.json", .{}) catch return;
        var guest = try Store.init(s.gpa, s.root);
        defer guest.strings.deinit();
        try guest.openAccount("guest");
        for (guest.notebooks.items) |nb| try s.putNotebook(nb);
        for (guest.notes.items) |n| {
            for (try guest.loadPages(a, n.id)) |p| try s.savePage(n.id, p);
            try s.putNote(n);
        }
        guest.dir.close();
        try s.root.rename("guest", try std.fmt.allocPrint(a, "guest-moved-{d}", .{std.time.milliTimestamp()}));
    }
};

/// Ids come from the cloud, so one that could leave the folder is written in hex.
fn fileName(buf: []u8, id: []const u8) []const u8 {
    const plain = id.len > 0 and id.len <= 120 and for (id) |c| {
        if (!(std.ascii.isAlphanumeric(c) or c == '-' or c == '_' or c == '~')) break false;
    } else true;
    if (plain) return std.fmt.bufPrint(buf, "{s}", .{id}) catch unreachable;
    var h: [20]u8 = undefined;
    std.crypto.hash.Sha1.hash(id, &h, .{});
    return std.fmt.bufPrint(buf, "x-{s}", .{std.fmt.fmtSliceHexLower(&h)}) catch unreachable;
}

fn pagePath(buf: []u8, note: []const u8, page: []const u8, end: []const u8) []const u8 {
    var n: [200]u8 = undefined;
    var p: [200]u8 = undefined;
    if (page.len == 0) return std.fmt.bufPrint(buf, "pages/{s}{s}", .{ fileName(&n, note), end }) catch unreachable;
    return std.fmt.bufPrint(buf, "pages/{s}/{s}{s}", .{ fileName(&n, note), fileName(&p, page), end }) catch unreachable;
}

const testing = std.testing;

test "notes and pages are still there after a restart" {
    var tmp = testing.tmpDir(.{});
    defer tmp.cleanup();
    var arena = std.heap.ArenaAllocator.init(testing.allocator);
    defer arena.deinit();
    const a = arena.allocator();
    var s = try Store.init(testing.allocator, tmp.dir);
    try s.openAccount("u1");
    try s.putNote(.{ .id = "n", .title = "Title" });
    try s.savePage("n", .{ .id = "p2", .index = 1, .updatedAt = 2, .content = "{\"a\":\n1}" });
    try s.savePage("n", .{ .id = "../evil", .index = 0, .updatedAt = 1 });
    s.dir.close();
    s.strings.deinit();
    s = try Store.init(testing.allocator, tmp.dir);
    defer s.strings.deinit();
    try s.openAccount("u1");
    defer s.dir.close();
    const pages = try s.loadPages(a, "n");
    try testing.expectEqual(2, pages.len);
    try testing.expectEqualStrings("../evil", pages[0].id);
    try testing.expectEqualStrings("{\"a\":\n1}", pages[1].content);
    try testing.expectEqualStrings("Title", (try s.getNote(a, "n")).?.title);
    try s.deletePage("n", "p2");
    try testing.expect((try s.record(a, "n")).isDeleted("p2", 2));
    try testing.expectEqual(1, (try s.loadPages(a, "n")).len);
}

test "a page changed here and elsewhere becomes two" {
    var tmp = testing.tmpDir(.{});
    defer tmp.cleanup();
    var arena = std.heap.ArenaAllocator.init(testing.allocator);
    defer arena.deinit();
    const a = arena.allocator();
    var s = try Store.init(testing.allocator, tmp.dir);
    defer s.strings.deinit();
    try s.openAccount("u1");
    defer s.dir.close();
    try s.savePage("n", .{ .id = "p", .updatedAt = 5, .content = "{\"texts\":[{\"id\":\"a\",\"text\":\"here\"}]}" });
    const theirs = Page{ .id = "p", .updatedAt = 6, .content = "{\"texts\":[{\"id\":\"b\",\"text\":\"there\"}]}" };
    try testing.expectError(error.ChangedHere, s.savePulledPage(a, "n", theirs, true, 4));
    try s.savePulledPage(a, "n", theirs, true, 5);
    try testing.expectEqual(2, (try s.loadPages(a, "n")).len);
    // Theirs with ours in it replaces ours
    const more = Page{ .id = "p", .updatedAt = 9, .content = "{\"texts\":[{\"id\":\"b\",\"text\":\"there\"},{\"id\":\"c\",\"text\":\"!\"}]}" };
    try s.savePulledPage(a, "n", more, true, 6);
    try testing.expectEqual(2, (try s.loadPages(a, "n")).len);
}

test "guest notes move into the account" {
    var tmp = testing.tmpDir(.{});
    defer tmp.cleanup();
    var arena = std.heap.ArenaAllocator.init(testing.allocator);
    defer arena.deinit();
    var s = try Store.init(testing.allocator, tmp.dir);
    defer s.strings.deinit();
    try s.openAccount("guest");
    try s.putNote(.{ .id = "n" });
    try s.savePage("n", .{ .id = "p" });
    s.dir.close();
    try s.openAccount("u1");
    defer s.dir.close();
    try s.adoptGuest();
    try testing.expectEqual(1, (try s.loadPages(arena.allocator(), "n")).len);
    try testing.expectError(error.FileNotFound, tmp.dir.access("guest", .{}));
}
