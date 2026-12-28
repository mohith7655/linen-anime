//! Decides which pages of a note go and which stay when it is synced. The same rules as PageSync.kt on the tablet.
const std = @import("std");
const model = @import("model.zig");
const Allocator = std.mem.Allocator;

/// Pages, each with the time it was last written on.
pub const Versions = std.StringArrayHashMapUnmanaged(i64);

/// What this computer knows about one note and its pages in the cloud.
pub const Record = struct {
    /// Deleted on this computer. Never forgotten, because a device that has not synced since can upload its copy again.
    deleted: Versions = .{},
    /// The pages that the server has confirmed to have.
    in_cloud: Versions = .{},
    /// Those of `deleted` that the server has confirmed to be gone.
    gone: Versions = .{},
    /// The `updatedAt` that the note had in the cloud when this computer was last level with it. 0 if it never was.
    version: i64 = 0,
    details: u64 = 0,

    pub fn isDeleted(r: Record, id: []const u8, updated_at: i64) bool {
        return if (r.deleted.get(id)) |at| updated_at <= at else false;
    }
    /// For a note that the cloud does not have, or no longer.
    pub fn forgetCloud(r: *Record) void {
        r.* = .{ .deleted = r.deleted };
    }
    pub fn setGone(r: *Record, a: Allocator, ids: []const []const u8) !void {
        for (ids) |id| {
            try r.gone.put(a, id, 1);
            _ = r.in_cloud.orderedRemove(id);
        }
    }
};

pub fn deleteInCloud(a: Allocator, r: Record) ![]const []const u8 {
    var out = std.ArrayList([]const u8).init(a);
    for (r.deleted.keys()) |id| if (!r.gone.contains(id)) try out.append(id);
    return out.toOwnedSlice();
}

pub fn toUpload(a: Allocator, local: Versions, r: Record) ![]const []const u8 {
    var out = std.ArrayList([]const u8).init(a);
    for (local.keys(), local.values()) |id, at| {
        const there = r.in_cloud.get(id);
        if ((there == null or there.? != at) and !r.isDeleted(id, at)) try out.append(id);
    }
    return out.toOwnedSlice();
}

pub fn isInCloud(a: Allocator, note: model.NoteMeta, local: Versions, r: Record) !bool {
    return r.version != 0 and r.details == note.details() and
        (try toUpload(a, local, r)).len == 0 and (try deleteInCloud(a, r)).len == 0;
}

/// Whether a page in the cloud has something that this computer has never seen.
pub fn isNews(in_cloud: i64, known: ?i64) bool {
    return known == null or in_cloud > known.?;
}

pub const Pull = struct {
    save: Versions = .{},
    /// Those of `save` that were changed here as well since the last sync.
    both: Versions = .{},
    remove: []const []const u8 = &.{},
    delete_again: Versions = .{},
};

pub fn pull(a: Allocator, local: Versions, cloud: Versions, r: Record) !Pull {
    var out = Pull{};
    for (cloud.keys(), cloud.values()) |id, at| {
        if (r.isDeleted(id, at)) {
            try out.delete_again.put(a, id, at);
            continue;
        }
        const here = local.get(id);
        const known = r.in_cloud.get(id);
        const same_as_known = here != null and known != null and here.? == known.?;
        const both = here != null and here.? != at and !same_as_known and isNews(at, known);
        if (both) try out.both.put(a, id, at);
        if (here == null or both or (same_as_known and at > here.?)) try out.save.put(a, id, at);
    }
    var remove = std.ArrayList([]const u8).init(a);
    for (local.keys(), local.values()) |id, at| {
        const known = r.in_cloud.get(id);
        if (!cloud.contains(id) and known != null and known.? == at) try remove.append(id);
    }
    out.remove = try remove.toOwnedSlice();
    return out;
}

const testing = std.testing;

fn versions(a: Allocator, list: anytype) !Versions {
    var v = Versions{};
    inline for (list) |x| try v.put(a, x[0], x[1]);
    return v;
}

test "pull takes news, keeps what is only here, and removes what was deleted elsewhere" {
    var arena = std.heap.ArenaAllocator.init(testing.allocator);
    defer arena.deinit();
    const a = arena.allocator();
    const local = try versions(a, .{ .{ "same", 5 }, .{ "older", 5 }, .{ "mine", 9 }, .{ "both", 8 }, .{ "new-here", 3 }, .{ "gone-there", 5 }, .{ "gone-but-written", 7 } });
    const cloud = try versions(a, .{ .{ "same", 5 }, .{ "older", 6 }, .{ "mine", 5 }, .{ "both", 7 }, .{ "new-there", 2 }, .{ "deleted", 4 }, .{ "deleted-then-written", 9 } });
    const r = Record{
        .in_cloud = try versions(a, .{ .{ "same", 5 }, .{ "older", 5 }, .{ "mine", 5 }, .{ "both", 5 }, .{ "gone-there", 5 }, .{ "gone-but-written", 5 } }),
        .deleted = try versions(a, .{ .{ "deleted", 5 }, .{ "deleted-then-written", 5 } }),
    };
    const p = try pull(a, local, cloud, r);
    try testing.expect(p.save.contains("older") and p.save.contains("both") and p.save.contains("new-there") and p.save.contains("deleted-then-written"));
    try testing.expectEqual(4, p.save.count());
    try testing.expectEqual(1, p.both.count());
    try testing.expectEqual(1, p.delete_again.count());
    try testing.expectEqual(1, p.remove.len);
    try testing.expectEqualStrings("gone-there", p.remove[0]);
}

test "upload has what changed here and nothing deleted" {
    var arena = std.heap.ArenaAllocator.init(testing.allocator);
    defer arena.deinit();
    const a = arena.allocator();
    const local = try versions(a, .{ .{ "same", 5 }, .{ "changed", 6 }, .{ "new", 1 }, .{ "deleted", 2 } });
    const r = Record{ .in_cloud = try versions(a, .{ .{ "same", 5 }, .{ "changed", 5 } }), .deleted = try versions(a, .{.{ "deleted", 2 }}) };
    try testing.expectEqual(2, (try toUpload(a, local, r)).len);
    try testing.expectEqual(1, (try deleteInCloud(a, r)).len);
}
