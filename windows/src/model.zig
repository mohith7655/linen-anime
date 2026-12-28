//! The notes as the Android app stores them.
//!
//! What is inside a page (ink, text, shapes, pictures) is kept as the exact JSON that came from the cloud. Changing a text
//! replaces only that text, so nothing the tablet wrote is lost, not even fields this program has never heard of.
const std = @import("std");
const Allocator = std.mem.Allocator;

pub const NotebookMeta = struct {
    id: []const u8 = "",
    title: []const u8 = "Untitled",
    colorHex: []const u8 = "#1E3A8A",
    coverStyle: []const u8 = "spine",
    coverIcon: []const u8 = "book",
    paperTemplate: []const u8 = "grid",
    paperColor: []const u8 = "black",
    createdAt: i64 = 0,
    updatedAt: i64 = 0,
    archived: bool = false,
};

pub const NoteMeta = struct {
    id: []const u8 = "",
    notebookId: ?[]const u8 = null,
    title: []const u8 = "Untitled Note",
    paperTemplate: []const u8 = "grid",
    paperColor: []const u8 = "black",
    aspectRatio: []const u8 = "a4",
    pageCount: i64 = 1,
    previewText: []const u8 = "",
    autoBeautify: bool = true,
    driveFileId: ?[]const u8 = null,
    drivePdfUpdatedAt: ?i64 = null,
    driveSyncStatus: []const u8 = "idle",
    createdAt: i64 = 0,
    updatedAt: i64 = 0,
    archived: bool = false,
    singlePageNote: bool = false,

    /// What a person changes about a note, apart from its pages.
    pub fn details(n: NoteMeta) u64 {
        var h = std.hash.Wyhash.init(7);
        for ([_][]const u8{ n.title, n.notebookId orelse "\x01", n.paperTemplate, n.paperColor, n.aspectRatio }) |s| {
            h.update(s);
            h.update("\x00");
        }
        h.update(&.{ @intFromBool(n.singlePageNote), @intFromBool(n.archived) });
        return h.final() >> 1; // Fits a signed JSON integer
    }
};

pub const Page = struct {
    id: []const u8,
    index: i64 = 0,
    paperTemplate: []const u8 = "grid",
    paperColor: []const u8 = "black",
    aspectRatio: ?[]const u8 = null,
    updatedAt: i64 = 0,
    /// The JSON of the page content, exactly as in the cloud once it is unzipped.
    content: []const u8 = "{}",
};

/// Copies a struct with all the strings in it.
pub fn dupe(a: Allocator, v: anytype) Allocator.Error!@TypeOf(v) {
    var out = v;
    inline for (@typeInfo(@TypeOf(v)).@"struct".fields) |f| {
        if (f.type == []const u8) @field(out, f.name) = try a.dupe(u8, @field(v, f.name));
        if (f.type == ?[]const u8) @field(out, f.name) = if (@field(v, f.name)) |s| try a.dupe(u8, s) else null;
    }
    return out;
}

// ---------------------------------------------------------------- choices the cloud accepts

pub const templates = [_][]const u8{ "blank", "dotted", "lined", "grid" };
pub const papers = [_][]const u8{ "white", "cream", "black" };
const ratios = [_][]const u8{ "a4", "a4_land", "a5", "a5_land", "letter", "letter_land", "tablet_16_10", "note_4_3", "square" };
const cover_styles = [_][]const u8{ "classic", "grid", "spine", "minimal", "corner", "diagonal" };
pub const cover_icons = [_][]const u8{ "book", "pen", "school", "lightbulb", "work", "star", "science", "globe" };
const drive_states = [_][]const u8{ "idle", "pending", "synced", "error" };

fn oneOf(list: []const []const u8, v: []const u8, otherwise: []const u8) []const u8 {
    for (list) |x| if (std.mem.eql(u8, x, v)) return x;
    return otherwise;
}
pub fn template(v: []const u8) []const u8 {
    return oneOf(&templates, v, "grid");
}
pub fn paper(v: []const u8) []const u8 {
    return oneOf(&papers, v, "black");
}
pub fn ratio(v: []const u8) []const u8 {
    return oneOf(&ratios, v, "a4");
}
pub fn coverStyle(v: []const u8) []const u8 {
    return oneOf(&cover_styles, v, "spine");
}
pub fn coverIcon(v: []const u8) []const u8 {
    return oneOf(&cover_icons, v, "book");
}
pub fn driveState(v: []const u8) []const u8 {
    return oneOf(&drive_states, v, "idle");
}

pub const Size = struct { w: f32, h: f32 };

pub fn pageSize(id: []const u8) Size {
    const sizes = [_]Size{
        .{ .w = 1240, .h = 1754 }, .{ .w = 1754, .h = 1240 }, .{ .w = 1050, .h = 1485 },
        .{ .w = 1485, .h = 1050 }, .{ .w = 1275, .h = 1650 }, .{ .w = 1650, .h = 1275 },
        .{ .w = 1600, .h = 1000 }, .{ .w = 1440, .h = 1080 }, .{ .w = 1280, .h = 1280 },
    };
    for (ratios, sizes) |r, s| if (std.mem.eql(u8, r, id)) return s;
    return sizes[0];
}

/// At most `max` characters, cut between two of them.
pub fn take(s: []const u8, max: usize) []const u8 {
    var i: usize = 0;
    var n: usize = 0;
    while (i < s.len and n < max) : (n += 1) i += std.unicode.utf8ByteSequenceLength(s[i]) catch 1;
    return s[0..@min(i, s.len)];
}

// ---------------------------------------------------------------- JSON that is passed on as it is

pub const Field = struct { key: []const u8, raw: []const u8 };

const Raw = struct {
    s: []const u8,
    i: usize = 0,

    fn space(r: *Raw) void {
        while (r.i < r.s.len and std.ascii.isWhitespace(r.s[r.i])) r.i += 1;
    }
    fn peek(r: *Raw) !u8 {
        r.space();
        if (r.i >= r.s.len) return error.BadJson;
        return r.s[r.i];
    }
    fn expect(r: *Raw, c: u8) !void {
        if (try r.peek() != c) return error.BadJson;
        r.i += 1;
    }
    fn string(r: *Raw) ![]const u8 {
        try r.expect('"');
        const from = r.i;
        while (r.i < r.s.len) : (r.i += 1) switch (r.s[r.i]) {
            '\\' => r.i += 1,
            '"' => {
                r.i += 1;
                return r.s[from .. r.i - 1];
            },
            else => {},
        };
        return error.BadJson;
    }
    /// Any value, untouched.
    fn value(r: *Raw) ![]const u8 {
        const first = try r.peek();
        const from = r.i;
        switch (first) {
            '"' => _ = try r.string(),
            '{', '[' => {
                var depth: usize = 0;
                while (r.i < r.s.len) switch (r.s[r.i]) {
                    '"' => _ = try r.string(),
                    '{', '[' => {
                        depth += 1;
                        r.i += 1;
                    },
                    '}', ']' => {
                        depth -= 1;
                        r.i += 1;
                        if (depth == 0) return r.s[from..r.i];
                    },
                    else => r.i += 1,
                };
                return error.BadJson;
            },
            else => while (r.i < r.s.len and std.mem.indexOfScalar(u8, ",]} \t\r\n", r.s[r.i]) == null) {
                r.i += 1;
            },
        }
        return r.s[from..r.i];
    }
};

pub fn splitObject(a: Allocator, raw: []const u8) ![]Field {
    var r = Raw{ .s = raw };
    var out = std.ArrayList(Field).init(a);
    try r.expect('{');
    if (try r.peek() == '}') return out.toOwnedSlice();
    while (true) {
        const key = try r.string();
        try r.expect(':');
        try out.append(.{ .key = key, .raw = try r.value() });
        if (try r.peek() == '}') return out.toOwnedSlice();
        try r.expect(',');
    }
}

pub fn splitArray(a: Allocator, raw: []const u8) ![][]const u8 {
    var r = Raw{ .s = raw };
    var out = std.ArrayList([]const u8).init(a);
    try r.expect('[');
    if (try r.peek() == ']') return out.toOwnedSlice();
    while (true) {
        try out.append(try r.value());
        if (try r.peek() == ']') return out.toOwnedSlice();
        try r.expect(',');
    }
}

pub fn joinObject(a: Allocator, fields: []const Field) ![]const u8 {
    var out = std.ArrayList(u8).init(a);
    try out.append('{');
    for (fields, 0..) |f, i| {
        if (i > 0) try out.append(',');
        try out.writer().print("\"{s}\":{s}", .{ f.key, f.raw });
    }
    try out.append('}');
    return out.toOwnedSlice();
}

pub fn joinArray(a: Allocator, items: []const []const u8) ![]const u8 {
    return std.fmt.allocPrint(a, "[{s}]", .{try std.mem.join(a, ",", items)});
}

pub fn getField(fields: []const Field, key: []const u8) ?[]const u8 {
    for (fields) |f| if (std.mem.eql(u8, f.key, key)) return f.raw;
    return null;
}

pub fn setField(a: Allocator, fields: []const Field, key: []const u8, raw: []const u8) ![]Field {
    var out = std.ArrayList(Field).init(a);
    try out.appendSlice(fields);
    for (out.items) |*f| if (std.mem.eql(u8, f.key, key)) {
        f.raw = raw;
        return out.toOwnedSlice();
    };
    try out.append(.{ .key = key, .raw = raw });
    return out.toOwnedSlice();
}

pub fn str(a: Allocator, s: []const u8) ![]const u8 {
    return std.json.stringifyAlloc(a, s, .{});
}

// ---------------------------------------------------------------- what is on a page

pub const Point = struct { x: f32 = 0, y: f32 = 0, pressure: f32 = 0.5, tilt: f32 = 0 };

pub const Stroke = struct {
    id: []const u8 = "",
    tool: []const u8 = "BALLPOINT",
    colorArgb: i64 = 0xFFE8E6E3,
    width: f32 = 3.2,
    alpha: f32 = 1,
    points: []const Point = &.{},
};

pub const EraserPath = struct { radius: f32 = 14, xs: []const f32 = &.{}, ys: []const f32 = &.{} };

pub const Text = struct {
    id: []const u8 = "",
    text: []const u8 = "",
    x: f32 = 0,
    baselineY: f32 = 0,
    fontSize: f32 = 40,
    colorArgb: i64 = 0xFFE8E6E3,
    alpha: f32 = 1,
    fontId: []const u8 = "caveat",
    bold: bool = false,
    eraserPaths: []const EraserPath = &.{},
    rainbow: bool = false,
};

pub const Shape = struct {
    id: []const u8 = "",
    kind: []const u8 = "rect",
    left: f32 = 0,
    top: f32 = 0,
    right: f32 = 160,
    bottom: f32 = 120,
    strokeColorArgb: i64 = 0xFFE8E6E3,
    strokeWidth: f32 = 3.5,
    alpha: f32 = 1,
};

pub const Image = struct { id: []const u8 = "", x: f32 = 80, y: f32 = 80, width: f32 = 360, height: f32 = 260, jpegBase64: []const u8 = "" };

pub const Content = struct {
    strokes: []const Stroke = &.{},
    texts: []const Text = &.{},
    shapes: []const Shape = &.{},
    images: []const Image = &.{},
    aspectRatio: ?[]const u8 = null,
    chapterId: ?[]const u8 = null,
    chapterTitle: ?[]const u8 = null,
    unlimitedCanvas: bool = false,
};

pub fn parseContent(a: Allocator, raw: []const u8) !Content {
    return std.json.parseFromSliceLeaky(Content, a, raw, .{ .ignore_unknown_fields = true, .allocate = .alloc_if_needed });
}

/// The JSON of one text, or null if it is not on the page.
pub fn rawText(a: Allocator, content: []const u8, id: []const u8) !?[]const u8 {
    const raw = getField(try splitObject(a, content), "texts") orelse return null;
    for (try splitArray(a, raw)) |item| if (try isText(a, item, id)) return item;
    return null;
}

fn isText(a: Allocator, raw: []const u8, id: []const u8) !bool {
    const this = getField(try splitObject(a, raw), "id") orelse return false;
    return std.mem.eql(u8, std.mem.trim(u8, this, "\""), id);
}

/// The content with one text added, replaced or (without `item`) taken away. Everything else stays byte for byte.
pub fn withRawText(a: Allocator, content: []const u8, id: []const u8, item: ?[]const u8) ![]const u8 {
    const fields = try splitObject(a, content);
    const old = if (getField(fields, "texts")) |raw| try splitArray(a, raw) else &[_][]const u8{};
    var items = std.ArrayList([]const u8).init(a);
    var found = false;
    for (old) |raw| {
        if (!try isText(a, raw, id)) {
            try items.append(raw);
        } else {
            found = true;
            if (item) |t| try items.append(t);
        }
    }
    if (!found) if (item) |t| try items.append(t);
    return joinObject(a, try setField(a, fields, "texts", try joinArray(a, items.items)));
}

pub fn withText(a: Allocator, content: []const u8, id: []const u8, item: ?Text) ![]const u8 {
    const t = item orelse return withRawText(a, content, id, null);
    const old = if (try rawText(a, content, id)) |raw| try splitObject(a, raw) else &[_]Field{};
    return withRawText(a, content, id, try joinObject(a, try textFields(a, old, t)));
}

fn textFields(a: Allocator, old: []const Field, t: Text) ![]const Field {
    var f: []const Field = old;
    const text = try str(a, t.text);
    const is_new = old.len == 0;
    // A text with other words is no longer what was read from the ink, and the holes rubbed into the letters no longer fit
    const changed = !is_new and !std.mem.eql(u8, getField(old, "text") orelse "", text);
    f = try setField(a, f, "id", try str(a, t.id));
    f = try setField(a, f, "text", text);
    f = try setField(a, f, "x", try std.fmt.allocPrint(a, "{d}", .{t.x}));
    f = try setField(a, f, "baselineY", try std.fmt.allocPrint(a, "{d}", .{t.baselineY}));
    f = try setField(a, f, "fontSize", try std.fmt.allocPrint(a, "{d}", .{t.fontSize}));
    f = try setField(a, f, "colorArgb", try std.fmt.allocPrint(a, "{d}", .{t.colorArgb}));
    f = try setField(a, f, "fontId", try str(a, t.fontId));
    f = try setField(a, f, "bold", if (t.bold) "true" else "false");
    f = try setField(a, f, "rainbow", if (t.rainbow) "true" else "false");
    if (is_new) {
        f = try setField(a, f, "alpha", "1.0");
        f = try setField(a, f, "sourceStrokes", "[]");
        f = try setField(a, f, "inkRightX", "0.0");
        f = try setField(a, f, "inkHeight", "0.0");
        f = try setField(a, f, "createdAt", try std.fmt.allocPrint(a, "{d}", .{std.time.milliTimestamp()}));
        f = try setField(a, f, "alternatives", "[]");
        f = try setField(a, f, "chances", "{}");
    } else if (changed) {
        f = try setField(a, f, "createdAt", "0"); // As the tablet does: this text is not to be joined with new ink
    }
    if (is_new or t.eraserPaths.len == 0) f = try setField(a, f, "eraserPaths", "[]");
    return f;
}

pub fn emptyContent(a: Allocator, aspect: []const u8, chapter_id: ?[]const u8, chapter_title: ?[]const u8, unlimited: bool) ![]const u8 {
    var f: []const Field = &.{
        .{ .key = "strokes", .raw = "[]" },
        .{ .key = "texts", .raw = "[]" },
        .{ .key = "shapes", .raw = "[]" },
        .{ .key = "images", .raw = "[]" },
        .{ .key = "unlimitedCanvas", .raw = if (unlimited) "true" else "false" },
    };
    f = try setField(a, f, "aspectRatio", try str(a, aspect));
    if (chapter_id) |c| {
        f = try setField(a, f, "chapterId", try str(a, c));
        f = try setField(a, f, "chapterTitle", try str(a, chapter_title orelse "Untitled Chapter"));
    }
    return joinObject(a, f);
}

/// Whether everything on the `other` page is on this one too. Ink that has become text counts as still there. Unlike on the
/// tablet a text with other words does not, because words are what gets typed here.
pub fn hasAllOf(a: Allocator, this: []const u8, other: []const u8) !bool {
    var have = std.StringHashMap(void).init(a);
    for (try marks(a, this)) |m| try have.put(m, {});
    for (try marks(a, other)) |m| if (!have.contains(m)) return false;
    return true;
}

fn marks(a: Allocator, raw: []const u8) ![]const []const u8 {
    const Id = struct { id: []const u8 = "" };
    const T = struct { id: []const u8 = "", text: []const u8 = "", sourceStrokes: []const Id = &.{} };
    const All = struct { strokes: []const Id = &.{}, texts: []const T = &.{}, shapes: []const Id = &.{}, images: []const Id = &.{} };
    const all = try std.json.parseFromSliceLeaky(All, a, raw, .{ .ignore_unknown_fields = true });
    var out = std.ArrayList([]const u8).init(a);
    for ([_][]const Id{ all.strokes, all.shapes, all.images }) |list| for (list) |x| try out.append(x.id);
    for (all.texts) |t| {
        try out.append(try std.fmt.allocPrint(a, "{s}\x00{s}", .{ t.id, t.text }));
        for (t.sourceStrokes) |s| try out.append(s.id);
    }
    return out.toOwnedSlice();
}

// ---------------------------------------------------------------- the cloud's wrapping

pub fn encodePayload(a: Allocator, content: []const u8) ![]const u8 {
    var zipped = std.ArrayList(u8).init(a);
    var in = std.io.fixedBufferStream(content);
    try std.compress.gzip.compress(in.reader(), zipped.writer(), .{});
    const enc = std.base64.standard.Encoder;
    return enc.encode(try a.alloc(u8, enc.calcSize(zipped.items.len)), zipped.items);
}

pub fn decodePayload(a: Allocator, payload: []const u8) ![]const u8 {
    if (payload.len == 0) return "{}";
    const dec = std.base64.standard.Decoder;
    const zipped = try a.alloc(u8, try dec.calcSizeForSlice(payload));
    try dec.decode(zipped, payload);
    var in = std.io.fixedBufferStream(zipped);
    var out = std.ArrayList(u8).init(a);
    try std.compress.gzip.decompress(in.reader(), out.writer());
    return out.toOwnedSlice();
}

// ---------------------------------------------------------------- ids

fn uuid(a: Allocator, bytes: [16]u8, version: u8) ![]const u8 {
    var b = bytes;
    b[6] = (b[6] & 0x0f) | (version << 4);
    b[8] = (b[8] & 0x3f) | 0x80;
    const h = std.fmt.bytesToHex(b, .lower);
    return std.fmt.allocPrint(a, "{s}-{s}-{s}-{s}-{s}", .{ h[0..8], h[8..12], h[12..16], h[16..20], h[20..32] });
}

pub fn newId(a: Allocator) ![]const u8 {
    var b: [16]u8 = undefined;
    std.crypto.random.bytes(&b);
    return uuid(a, b, 4);
}

/// The same id for the same name, equal to `UUID.nameUUIDFromBytes` on the tablet.
pub fn namedId(a: Allocator, name: []const u8) ![]const u8 {
    var b: [16]u8 = undefined;
    std.crypto.hash.Md5.hash(name, &b, .{});
    return uuid(a, b, 3);
}

// ---------------------------------------------------------------- profiles, see Profiles.kt

pub const Profile = struct { id: []const u8, name: []const u8, createdAt: i64 = 0 };

pub fn profiles(a: Allocator, notebooks: []const NotebookMeta) ![]Profile {
    var out = std.ArrayList(Profile).init(a);
    try out.append(.{ .id = "main", .name = "Me" });
    for (notebooks) |nb| {
        if (!nb.archived or !std.mem.startsWith(u8, nb.id, "profile~") or std.mem.eql(u8, nb.coverStyle, "minimal")) continue;
        const id = nb.id["profile~".len..];
        if (std.mem.eql(u8, id, "main")) out.items[0].name = nb.title else try out.append(.{ .id = id, .name = nb.title, .createdAt = nb.createdAt });
    }
    std.mem.sort(Profile, out.items[1..], {}, struct {
        fn less(_: void, x: Profile, y: Profile) bool {
            return x.createdAt < y.createdAt;
        }
    }.less);
    return out.toOwnedSlice();
}

/// Whose notebook or note this is. A note goes with its notebook.
pub fn ownerOf(all: []const Profile, id: []const u8) []const u8 {
    if (std.mem.indexOfScalar(u8, id, '~')) |i| for (all) |p| if (std.mem.eql(u8, p.id, id[0..i])) return p.id;
    return "main";
}

pub fn ownId(a: Allocator, profile: []const u8) ![]const u8 {
    const id = try newId(a);
    return if (std.mem.eql(u8, profile, "main")) id else std.fmt.allocPrint(a, "{s}~{s}", .{ profile, id });
}

// ---------------------------------------------------------------- tests

const testing = std.testing;

test "changing a text leaves all the rest as it was" {
    var arena = std.heap.ArenaAllocator.init(testing.allocator);
    defer arena.deinit();
    const a = arena.allocator();
    const page =
        \\{"strokes":[{"id":"s1","points":[{"x":1.10,"y":2.0,"t":1766000000001}]}],"texts":[{"id":"a","text":"x \"q\" }]","future":{"k":[1,2]},"x":1.0},{"id":"b","text":"b"}],"later":[true]}
    ;
    const out = try withText(a, page, "a", .{ .id = "a", .text = "new\nline", .x = 5 });
    const f = try splitObject(a, out);
    try testing.expectEqualStrings("[{\"id\":\"s1\",\"points\":[{\"x\":1.10,\"y\":2.0,\"t\":1766000000001}]}]", getField(f, "strokes").?);
    try testing.expectEqualStrings("[true]", getField(f, "later").?);
    const texts = try splitArray(a, getField(f, "texts").?);
    try testing.expectEqual(2, texts.len);
    try testing.expectEqualStrings("{\"id\":\"b\",\"text\":\"b\"}", texts[1]);
    try testing.expectEqualStrings("{\"k\":[1,2]}", getField(try splitObject(a, texts[0]), "future").?);
    const c = try parseContent(a, out);
    try testing.expectEqualStrings("new\nline", c.texts[0].text);
    const gone = try parseContent(a, try withText(a, out, "a", null));
    try testing.expectEqual(1, gone.texts.len);
    const added = try parseContent(a, try withText(a, "{}", "n", .{ .id = "n", .text = "hi" }));
    try testing.expectEqualStrings("hi", added.texts[0].text);
}

test "payload survives the way to the cloud and back" {
    var arena = std.heap.ArenaAllocator.init(testing.allocator);
    defer arena.deinit();
    const a = arena.allocator();
    const text = "{\"texts\":[{\"text\":\"నమస్తే ✨\"}]}" ** 200;
    const packed_ = try encodePayload(a, text);
    try testing.expect(packed_.len < text.len / 10);
    try testing.expectEqualStrings(text, try decodePayload(a, packed_));
    // Made by java.util.zip's twin in Python: gzip.compress(b'{"strokes":[]}')
    try testing.expectEqualStrings("{}", try decodePayload(a, ""));
}

test "ink that became text still counts, other words do not" {
    var arena = std.heap.ArenaAllocator.init(testing.allocator);
    defer arena.deinit();
    const a = arena.allocator();
    const ink = "{\"strokes\":[{\"id\":\"s\"}]}";
    const read = "{\"texts\":[{\"id\":\"t\",\"text\":\"one\",\"sourceStrokes\":[{\"id\":\"s\"}]}]}";
    const other = "{\"texts\":[{\"id\":\"t\",\"text\":\"two\",\"sourceStrokes\":[{\"id\":\"s\"}]}]}";
    try testing.expect(try hasAllOf(a, read, ink));
    try testing.expect(!try hasAllOf(a, ink, read));
    try testing.expect(!try hasAllOf(a, other, read));
}

test "ids match those of the tablet" {
    var arena = std.heap.ArenaAllocator.init(testing.allocator);
    defer arena.deinit();
    // UUID.nameUUIDFromBytes("hello".toByteArray())
    try testing.expectEqualStrings("5d41402a-bc4b-3a76-b971-9d911017c592", try namedId(arena.allocator(), "hello"));
}

test "a new unlimited canvas is one for the tablet too" {
    var arena = std.heap.ArenaAllocator.init(std.testing.allocator);
    defer arena.deinit();
    const a = arena.allocator();
    const k = try parseContent(a, try emptyContent(a, "a4", "c1", "Waves", true));
    try std.testing.expect(k.unlimitedCanvas);
    try std.testing.expectEqualStrings("c1", k.chapterId.?);
    try std.testing.expect(!(try parseContent(a, try emptyContent(a, "a4", null, null, false))).unlimitedCanvas);
}
