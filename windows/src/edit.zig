//! Text that is being typed: a caret, a selection, and line breaks that move while the text changes.
//!
//! The tablet never breaks a line by itself, so a paragraph typed here is stored with its breaks. While it is being typed
//! those are kept apart from the ones made with Enter. Stored, they are the ones that still have the space in front of them.
const std = @import("std");
const gfx = @import("gfx.zig");
const Allocator = std.mem.Allocator;

/// A break in place of a space.
pub const soft: u16 = 0x2028;
/// A break where there was no space, for example within a very long word.
pub const extra: u16 = 0x2029;

pub const Edit = struct {
    a: Allocator,
    buf: std.ArrayListUnmanaged(u16) = .{},
    caret: usize = 0,
    /// The other end of the selection.
    anchor: usize = 0,

    pub fn init(a: Allocator, words: []const u8) !Edit {
        var e = Edit{ .a = a };
        try e.set(words);
        return e;
    }
    pub fn deinit(e: *Edit) void {
        e.buf.deinit(e.a);
    }
    pub fn set(e: *Edit, words: []const u8) !void {
        const wide = try std.unicode.utf8ToUtf16LeAlloc(e.a, words);
        defer e.a.free(wide);
        e.buf.clearRetainingCapacity();
        try e.buf.appendSlice(e.a, wide);
        e.caret = e.buf.items.len;
        e.anchor = e.caret;
    }
    /// What gets stored.
    pub fn text(e: Edit, a: Allocator) ![]const u8 {
        return plain(a, e.buf.items);
    }
    pub fn from(e: Edit) usize {
        return @min(e.caret, e.anchor);
    }
    pub fn to(e: Edit) usize {
        return @max(e.caret, e.anchor);
    }
    pub fn selected(e: Edit) []const u16 {
        return e.buf.items[e.from()..e.to()];
    }

    pub fn insert(e: *Edit, wide: []const u16) !void {
        const at = e.from();
        try e.buf.replaceRange(e.a, at, e.to() - at, wide);
        e.caret = at + wide.len;
        e.anchor = e.caret;
    }
    pub fn moveTo(e: *Edit, pos: usize, keep_anchor: bool) void {
        e.caret = @min(pos, e.buf.items.len);
        if (!keep_anchor) e.anchor = e.caret;
    }
    pub fn before(e: Edit, pos: usize) usize {
        if (pos == 0) return 0;
        const low = e.buf.items[pos - 1];
        return pos - @as(usize, if (pos > 1 and low >= 0xDC00 and low < 0xE000) 2 else 1);
    }
    pub fn wordLeft(e: Edit, start: usize) usize {
        var i = start;
        while (i > 0 and isSpace(e.buf.items[i - 1])) i -= 1;
        while (i > 0 and !isSpace(e.buf.items[i - 1])) i -= 1;
        return i;
    }
    pub fn wordRight(e: Edit, start: usize) usize {
        var i = start;
        while (i < e.buf.items.len and !isSpace(e.buf.items[i])) i += 1;
        while (i < e.buf.items.len and isSpace(e.buf.items[i])) i += 1;
        return i;
    }
    pub fn lineStart(e: Edit, pos: usize) usize {
        var i = pos;
        while (i > 0 and !isBreak(e.buf.items[i - 1])) i -= 1;
        return i;
    }
    pub fn lineEnd(e: Edit, pos: usize) usize {
        var i = pos;
        while (i < e.buf.items.len and !isBreak(e.buf.items[i])) i += 1;
        return i;
    }
    /// Takes away the selection, or everything from the caret to `other`.
    pub fn delete(e: *Edit, other: usize) !void {
        if (e.caret == e.anchor) e.anchor = other;
        try e.insert(&.{});
    }

    /// Breaks the lines anew so that none is wider than `width`.
    pub fn reflow(e: *Edit, g: *gfx.Gfx, font: gfx.Font, bold: bool, size: f32, width: f32) !void {
        // Without the breaks from before
        var i: usize = 0;
        while (i < e.buf.items.len) switch (e.buf.items[i]) {
            soft => {
                e.buf.items[i] = ' ';
                i += 1;
            },
            extra => {
                _ = e.buf.orderedRemove(i);
                if (e.caret > i) e.caret -= 1;
                if (e.anchor > i) e.anchor -= 1;
            },
            else => i += 1,
        };
        const l = try g.pageText(e.buf.items, font, bold, size, width);
        defer l.free();
        const lines = try l.lines(e.a);
        defer e.a.free(lines);
        var end: usize = 0;
        var added: usize = 0;
        for (lines, 0..) |line, n| {
            end += line.length;
            if (n + 1 == lines.len or line.newlineLength > 0) continue;
            const at = end + added;
            if (at > 0 and e.buf.items[at - 1] == ' ') {
                e.buf.items[at - 1] = soft;
            } else {
                try e.buf.insert(e.a, at, extra);
                if (e.caret >= at) e.caret += 1;
                if (e.anchor >= at) e.anchor += 1;
                added += 1;
            }
        }
    }

    /// Finds the stored breaks that are only there because the line was full, so that they can move again.
    pub fn softenBreaks(e: *Edit, g: *gfx.Gfx, font: gfx.Font, bold: bool, size: f32, width: f32) !void {
        var i: usize = 1;
        while (i + 1 < e.buf.items.len) : (i += 1) {
            if (e.buf.items[i] != '\n' or e.buf.items[i - 1] != ' ' or isSpace(e.buf.items[i + 1])) continue;
            var next = i + 1;
            while (next < e.buf.items.len and !isSpace(e.buf.items[next])) next += 1;
            const l = try g.pageText(e.buf.items[e.lineStart(i)..i], font, bold, size, null);
            defer l.free();
            const word = try g.pageText(e.buf.items[i + 1 .. next], font, bold, size, null);
            defer word.free();
            if (l.size().w + word.size().w < width - 2) continue;
            _ = e.buf.orderedRemove(i - 1);
            if (e.caret >= i) e.caret -= 1;
            if (e.anchor >= i) e.anchor -= 1;
            i -= 1;
            e.buf.items[i] = soft;
        }
    }
};

fn isBreak(ch: u16) bool {
    return ch == '\n' or ch == soft or ch == extra;
}
fn isSpace(ch: u16) bool {
    return ch == ' ' or ch == '\t' or isBreak(ch);
}

/// UTF-8 with ordinary line breaks. Half a surrogate pair is left out.
pub fn plain(a: Allocator, wide: []const u16) ![]const u8 {
    var out = std.ArrayList(u16).init(a);
    defer out.deinit();
    for (wide, 0..) |ch, i| {
        const high = ch >= 0xD800 and ch < 0xDC00;
        const low = ch >= 0xDC00 and ch < 0xE000;
        if (high and (i + 1 == wide.len or wide[i + 1] < 0xDC00 or wide[i + 1] >= 0xE000)) continue;
        if (low and (i == 0 or wide[i - 1] < 0xD800 or wide[i - 1] >= 0xDC00)) continue;
        if (ch == soft) try out.append(' ');
        try out.append(if (isBreak(ch)) '\n' else ch);
    }
    return std.unicode.utf16LeToUtf8Alloc(a, out.items);
}

/// Text from the clipboard, with one kind of line break and nothing that cannot be seen.
pub fn cleaned(a: Allocator, wide: []const u16, one_line: bool) ![]const u16 {
    var out = std.ArrayList(u16).init(a);
    for (wide, 0..) |ch, i| {
        if (ch == '\r' and i + 1 < wide.len and wide[i + 1] == '\n') continue;
        if (ch == '\r' or ch == '\n') {
            try out.append(if (one_line) ' ' else '\n');
        } else if (ch == '\t') {
            try out.appendSlice(&.{ ' ', ' ', ' ', ' ' });
        } else if (ch == 0xA0) {
            try out.append(' ');
        } else if (ch >= 32 and ch != 127) try out.append(ch);
    }
    return out.toOwnedSlice();
}

const testing = std.testing;

fn testGfx() !*gfx.Gfx {
    const S = struct {
        var g: ?gfx.Gfx = null;
    };
    if (S.g == null) {
        _ = @import("win.zig").c.CoInitializeEx(null, 2);
        S.g = try gfx.Gfx.init(std.heap.page_allocator);
    }
    return &S.g.?;
}

test "a full line breaks, and closes again when there is room" {
    const g = try testGfx();
    const font = gfx.page_fonts[0];
    var e = try Edit.init(testing.allocator, "one two three four five six seven eight nine ten\nafter enter");
    defer e.deinit();
    var arena = std.heap.ArenaAllocator.init(testing.allocator);
    defer arena.deinit();
    const a = arena.allocator();
    try e.reflow(g, font, false, 50, 300);
    const narrow = try e.text(a);
    try testing.expect(std.mem.count(u8, narrow, "\n") > 2);
    try e.reflow(g, font, false, 50, 5000);
    try testing.expectEqualStrings("one two three four five six seven eight nine ten\nafter enter", try e.text(a));
    // Stored and opened again it still knows which breaks may move
    var again = try Edit.init(testing.allocator, narrow);
    defer again.deinit();
    try again.softenBreaks(g, font, false, 50, 300);
    try again.reflow(g, font, false, 50, 5000);
    try testing.expectEqualStrings("one two three four five six seven eight nine ten\nafter enter", try again.text(a));
}

test "a word wider than the page is broken and mended" {
    const g = try testGfx();
    const font = gfx.page_fonts[0];
    var e = try Edit.init(testing.allocator, "w" ** 80);
    defer e.deinit();
    var arena = std.heap.ArenaAllocator.init(testing.allocator);
    defer arena.deinit();
    try e.reflow(g, font, false, 50, 300);
    try testing.expect(std.mem.count(u8, try e.text(arena.allocator()), "\n") > 2);
    try testing.expectEqual(e.buf.items.len, e.caret);
    try e.reflow(g, font, false, 50, 9000);
    try testing.expectEqual(80, e.buf.items.len);
    try testing.expectEqual(80, e.caret);
}

test "all fonts are found by their names" {
    const g = try testGfx();
    for (gfx.page_fonts) |f| {
        var name: [100:0]u16 = undefined;
        _ = try g.familyName(f.family, &name);
    }
}

test "emoji are deleted whole and half ones never stored" {
    var e = try Edit.init(testing.allocator, "a✨😀");
    defer e.deinit();
    try e.delete(e.before(e.caret));
    try testing.expectEqual(2, e.buf.items.len);
    try e.insert(&.{0xD83D});
    const t = try e.text(testing.allocator);
    defer testing.allocator.free(t);
    try testing.expectEqualStrings("a✨", t);
}

test "text from the clipboard" {
    var arena = std.heap.ArenaAllocator.init(testing.allocator);
    defer arena.deinit();
    const wide = std.unicode.utf8ToUtf16LeStringLiteral("a\r\nb\tc\x07\rd");
    try testing.expectEqualStrings("a\nb    c\nd", try plain(arena.allocator(), try cleaned(arena.allocator(), wide, false)));
    try testing.expectEqualStrings("a b    c d", try plain(arena.allocator(), try cleaned(arena.allocator(), wide, true)));
}
