//! Drawing with Direct2D and DirectWrite: colors, shapes, icons, and text in the fonts of the Android app.
const std = @import("std");
const w = @import("win.zig");
const c = w.c;
const check = w.check;
const Allocator = std.mem.Allocator;

pub const Rect = struct {
    x: f32,
    y: f32,
    w: f32,
    h: f32,
    pub fn has(r: Rect, px: f32, py: f32) bool {
        return px >= r.x and px < r.x + r.w and py >= r.y and py < r.y + r.h;
    }
    pub fn inset(r: Rect, d: f32) Rect {
        return .{ .x = r.x + d, .y = r.y + d, .w = r.w - 2 * d, .h = r.h - 2 * d };
    }
    pub fn d2(r: Rect) c.D2D1_RECT_F {
        return .{ .left = r.x, .top = r.y, .right = r.x + r.w, .bottom = r.y + r.h };
    }
    pub fn meets(r: Rect, o: Rect) bool {
        return r.x < o.x + o.w and o.x < r.x + r.w and r.y < o.y + o.h and o.y < r.y + r.h;
    }
};

pub const Color = u32; // ARGB

pub fn d2color(argb: Color) c.D2D1_COLOR_F {
    const f = struct {
        fn part(v: u32, shift: u5) f32 {
            return @as(f32, @floatFromInt((v >> shift) & 0xFF)) / 255;
        }
    }.part;
    return .{ .r = f(argb, 16), .g = f(argb, 8), .b = f(argb, 0), .a = f(argb, 24) };
}
pub fn faded(argb: Color, alpha: f32) Color {
    const a: u32 = @intFromFloat(std.math.clamp(alpha, 0, 1) * @as(f32, @floatFromInt(argb >> 24)));
    return (argb & 0xFFFFFF) | (a << 24);
}
pub fn pt(x: f32, y: f32) c.D2D1_POINT_2F {
    return .{ .x = x, .y = y };
}

// ---------------------------------------------------------------- fonts

const files = [_][]const u8{
    @embedFile("bricolage_grotesque_bold.ttf"), @embedFile("bricolage_grotesque_extrabold.ttf"), @embedFile("caveat_medium.ttf"),
    @embedFile("dancing_script.ttf"),           @embedFile("dm_sans.ttf"),                       @embedFile("inter_medium.ttf"),
    @embedFile("inter_bold.ttf"),               @embedFile("jetbrains_mono_medium.ttf"),         @embedFile("jetbrains_mono_bold.ttf"),
    @embedFile("kalam_regular.ttf"),            @embedFile("kalam_bold.ttf"),                    @embedFile("noto_serif_regular.ttf"),
    @embedFile("noto_serif_bold.ttf"),          @embedFile("patrick_hand.ttf"),
};

pub const Font = struct {
    id: []const u8,
    label: []const u8,
    family: [*:0]const u16,
    regular: u16 = 400,
    bold: u16 = 700,
    /// Of the letters at size 1, from the font files. Android places lines by these.
    ascent: f32,
    descent: f32,
    capital: f32,

    pub fn lineHeight(f: Font, size: f32) f32 {
        return (f.ascent + f.descent) * 1.18 * size;
    }
    /// The size of new text, which has capitals as tall as on the tablet.
    pub fn usualSize(f: Font) f32 {
        return std.math.clamp(31 / f.capital, 20, 240);
    }
};

pub const page_fonts = [_]Font{
    .{ .id = "caveat", .label = "Caveat", .family = w.L("Caveat"), .ascent = 0.96, .descent = 0.30, .capital = 0.61 },
    .{ .id = "patrick_hand", .label = "Patrick Hand", .family = w.L("Patrick Hand"), .ascent = 1.042, .descent = 0.312, .capital = 0.661 },
    .{ .id = "dancing_script", .label = "Dancing Script", .family = w.L("Dancing Script"), .ascent = 0.92, .descent = 0.28, .capital = 0.72 },
    .{ .id = "dm_sans", .label = "DM Sans", .family = w.L("DM Sans"), .ascent = 0.992, .descent = 0.31, .capital = 0.70 },
    .{ .id = "inter", .label = "Inter", .family = w.L("Inter"), .regular = 500, .ascent = 0.96875, .descent = 0.2412, .capital = 0.7275 },
    .{ .id = "bricolage", .label = "Bricolage", .family = w.L("Bricolage Grotesque"), .regular = 700, .bold = 800, .ascent = 0.93, .descent = 0.27, .capital = 0.66 },
    .{ .id = "noto_serif", .label = "Noto Serif", .family = w.L("Noto Serif"), .ascent = 0.92773, .descent = 0.24414, .capital = 0.7139 },
    .{ .id = "jetbrains_mono", .label = "JetBrains Mono", .family = w.L("JetBrains Mono"), .regular = 500, .ascent = 1.02, .descent = 0.30, .capital = 0.73 },
    // No longer offered, but notes that use it keep it
    .{ .id = "kalam", .label = "Kalam", .family = w.L("Kalam"), .ascent = 1.063, .descent = 0.531, .capital = 0.739 },
};
pub const offered_fonts = page_fonts.len - 1;

pub fn pageFont(id: []const u8) Font {
    for (page_fonts) |f| if (std.mem.eql(u8, f.id, id)) return f;
    return page_fonts[0];
}

pub const Face = enum { title, body, label };

/// Hands the fonts inside the program to DirectWrite, without writing them to disk.
const Loader = struct {
    const Stream = extern struct { vtbl: *const StreamVtbl, index: u32 };
    const StreamVtbl = extern struct {
        query: *const fn (*Stream, *const c.GUID, *?*anyopaque) callconv(.winapi) c.HRESULT = &streamQuery,
        add: *const fn (*Stream) callconv(.winapi) c.ULONG = &streamRef,
        release: *const fn (*Stream) callconv(.winapi) c.ULONG = &streamRef,
        read: *const fn (*Stream, *?*const anyopaque, u64, u64, *?*anyopaque) callconv(.winapi) c.HRESULT = &read,
        done: *const fn (*Stream, ?*anyopaque) callconv(.winapi) void = &done,
        size: *const fn (*Stream, *u64) callconv(.winapi) c.HRESULT = &size,
        time: *const fn (*Stream, *u64) callconv(.winapi) c.HRESULT = &time,
    };
    const LoaderObj = extern struct { vtbl: *const LoaderVtbl };
    const LoaderVtbl = extern struct {
        query: *const fn (*LoaderObj, *const c.GUID, *?*anyopaque) callconv(.winapi) c.HRESULT = &loaderQuery,
        add: *const fn (*LoaderObj) callconv(.winapi) c.ULONG = &loaderRef,
        release: *const fn (*LoaderObj) callconv(.winapi) c.ULONG = &loaderRef,
        create: *const fn (*LoaderObj, *const u32, u32, *?*Stream) callconv(.winapi) c.HRESULT = &create,
    };
    const stream_vtbl = StreamVtbl{};
    const loader_vtbl = LoaderVtbl{};
    var loader = LoaderObj{ .vtbl = &loader_vtbl };
    var streams: [files.len]Stream = undefined;

    const iid_unknown = c.GUID{ .Data1 = 0, .Data2 = 0, .Data3 = 0, .Data4 = .{ 0xC0, 0, 0, 0, 0, 0, 0, 0x46 } };
    const iid_stream = c.GUID{ .Data1 = 0x6D4865FE, .Data2 = 0x0AB8, .Data3 = 0x4D91, .Data4 = .{ 0x8F, 0x62, 0x5D, 0xD6, 0xBE, 0x34, 0xA3, 0xE0 } };
    const iid_loader = c.GUID{ .Data1 = 0x727CAD4E, .Data2 = 0xD6AF, .Data3 = 0x4C9E, .Data4 = .{ 0x8A, 0x08, 0xD6, 0x95, 0xB1, 0x1C, 0xAA, 0x49 } };

    /// DirectWrite also asks for newer interfaces, which these are not.
    fn answer(self: *anyopaque, asked: *const c.GUID, own: c.GUID, out: *?*anyopaque) c.HRESULT {
        const known = std.meta.eql(asked.*, own) or std.meta.eql(asked.*, iid_unknown);
        out.* = if (known) self else null;
        return if (known) 0 else c.E_NOINTERFACE;
    }
    fn streamQuery(s: *Stream, id: *const c.GUID, out: *?*anyopaque) callconv(.winapi) c.HRESULT {
        return answer(s, id, iid_stream, out);
    }
    fn streamRef(_: *Stream) callconv(.winapi) c.ULONG {
        return 1;
    }
    fn read(s: *Stream, out: *?*const anyopaque, offset: u64, len: u64, context: *?*anyopaque) callconv(.winapi) c.HRESULT {
        const f = files[s.index];
        context.* = null;
        if (offset > f.len or len > f.len - offset) return c.E_FAIL;
        out.* = f.ptr + offset;
        return 0;
    }
    fn done(_: *Stream, _: ?*anyopaque) callconv(.winapi) void {}
    fn size(s: *Stream, out: *u64) callconv(.winapi) c.HRESULT {
        out.* = files[s.index].len;
        return 0;
    }
    fn time(_: *Stream, out: *u64) callconv(.winapi) c.HRESULT {
        out.* = 0;
        return 0;
    }
    fn loaderQuery(l: *LoaderObj, id: *const c.GUID, out: *?*anyopaque) callconv(.winapi) c.HRESULT {
        return answer(l, id, iid_loader, out);
    }
    fn loaderRef(_: *LoaderObj) callconv(.winapi) c.ULONG {
        return 1;
    }
    fn create(_: *LoaderObj, key: *const u32, _: u32, out: *?*Stream) callconv(.winapi) c.HRESULT {
        streams[key.*] = .{ .vtbl = &stream_vtbl, .index = key.* };
        out.* = &streams[key.*];
        return 0;
    }
};

/// Windows 10 1703. The headers that come with Zig end just before it.
const FontSetBuilder1 = extern struct {
    vtbl: *const extern struct {
        base: [7]*const anyopaque,
        addFontFile: *const fn (*FontSetBuilder1, ?*c.IDWriteFontFile) callconv(.winapi) c.HRESULT,
    },
    const iid = c.GUID{ .Data1 = 0x3FF7715F, .Data2 = 0x3CDC, .Data3 = 0x4DC6, .Data4 = .{ 0x9B, 0x72, 0xEC, 0x56, 0x21, 0xDC, 0xCA, 0xFD } };
};

const iid_factory3 = c.GUID{ .Data1 = 0x9A1B41C3, .Data2 = 0xD3BB, .Data3 = 0x466A, .Data4 = .{ 0x87, 0xFC, 0xFE, 0x67, 0x55, 0x6A, 0x3B, 0x65 } };
const iid_d2d = c.GUID{ .Data1 = 0x06152247, .Data2 = 0x6F50, .Data3 = 0x465A, .Data4 = .{ 0x92, 0x45, 0x11, 0x8B, 0xFD, 0x3B, 0x60, 0x07 } };
const clsid_wic = c.GUID{ .Data1 = 0xCACAF262, .Data2 = 0x9370, .Data3 = 0x4615, .Data4 = .{ 0xA1, 0x3B, 0x9F, 0x55, 0x39, 0xDA, 0x4C, 0x0A } };
const iid_wic = c.GUID{ .Data1 = 0xEC5EC8A9, .Data2 = 0xC395, .Data3 = 0x4314, .Data4 = .{ 0x9C, 0x77, 0x54, 0xD7, 0xA9, 0x35, 0xFF, 0x70 } };
const pixel_format = c.GUID{ .Data1 = 0x6FDDC324, .Data2 = 0x4E03, .Data3 = 0x4BFE, .Data4 = .{ 0xB1, 0x85, 0x3D, 0x77, 0x76, 0x8D, 0xC9, 0x10 } }; // 32bpp PBGRA

pub fn release(p: anytype) void {
    const u: *c.IUnknown = @ptrCast(@alignCast(p));
    _ = u.lpVtbl.*.Release.?(u);
}

// ---------------------------------------------------------------- the painter

pub const Layout = struct {
    p: *c.IDWriteTextLayout,

    pub fn free(l: Layout) void {
        release(l.p);
    }
    pub const Hit = struct { x: f32, y: f32, h: f32, from: u32, len: u32 };
    /// Where a caret in front of this letter stands.
    pub fn at(l: Layout, pos: usize) Hit {
        var x: f32 = 0;
        var y: f32 = 0;
        var m: c.DWRITE_HIT_TEST_METRICS = undefined;
        _ = l.p.lpVtbl.*.HitTestTextPosition.?(l.p, @intCast(pos), 0, &x, &y, &m);
        return .{ .x = x, .y = y, .h = m.height, .from = m.textPosition, .len = m.length };
    }
    /// The letter boundary nearest to a point.
    pub fn near(l: Layout, x: f32, y: f32) usize {
        var trailing: c.BOOL = 0;
        var inside: c.BOOL = 0;
        var m: c.DWRITE_HIT_TEST_METRICS = undefined;
        _ = l.p.lpVtbl.*.HitTestPoint.?(l.p, x, y, &trailing, &inside, &m);
        return m.textPosition + if (trailing != 0) m.length else 0;
    }
    pub fn size(l: Layout) struct { w: f32, h: f32 } {
        var m: c.DWRITE_TEXT_METRICS = undefined;
        _ = l.p.lpVtbl.*.GetMetrics.?(l.p, &m);
        return .{ .w = m.widthIncludingTrailingWhitespace, .h = m.height };
    }
    pub fn lines(l: Layout, a: Allocator) ![]c.DWRITE_LINE_METRICS {
        var n: u32 = 0;
        _ = l.p.lpVtbl.*.GetLineMetrics.?(l.p, null, 0, &n);
        const out = try a.alloc(c.DWRITE_LINE_METRICS, n);
        try check(l.p.lpVtbl.*.GetLineMetrics.?(l.p, out.ptr, n, &n));
        return out;
    }
    /// The boxes behind marked text.
    pub fn marked(l: Layout, a: Allocator, from: usize, to: usize, ox: f32, oy: f32) ![]c.DWRITE_HIT_TEST_METRICS {
        var n: u32 = 0;
        _ = l.p.lpVtbl.*.HitTestTextRange.?(l.p, @intCast(from), @intCast(to - from), ox, oy, null, 0, &n);
        const out = try a.alloc(c.DWRITE_HIT_TEST_METRICS, n);
        try check(l.p.lpVtbl.*.HitTestTextRange.?(l.p, @intCast(from), @intCast(to - from), ox, oy, out.ptr, n, &n));
        return out[0..n];
    }
};

pub const Align = enum { left, center, right };

pub const Gfx = struct {
    a: Allocator,
    d2d: *c.ID2D1Factory,
    dw: *c.IDWriteFactory3,
    wic: *c.IWICImagingFactory,
    fonts: *c.IDWriteFontCollection,
    round: *c.ID2D1StrokeStyle,
    dashed: *c.ID2D1StrokeStyle,
    formats: std.AutoHashMapUnmanaged(u64, *c.IDWriteTextFormat) = .{},
    paths: std.AutoHashMapUnmanaged(usize, *c.ID2D1PathGeometry) = .{},

    pub fn init(a: Allocator) !Gfx {
        var g: Gfx = undefined;
        g.a = a;
        g.formats = .{};
        g.paths = .{};
        try check(c.D2D1CreateFactory(c.D2D1_FACTORY_TYPE_SINGLE_THREADED, &iid_d2d, null, @ptrCast(&g.d2d)));
        try check(c.DWriteCreateFactory(c.DWRITE_FACTORY_TYPE_SHARED, &iid_factory3, @ptrCast(&g.dw)));
        try check(c.CoCreateInstance(&clsid_wic, null, c.CLSCTX_INPROC_SERVER, &iid_wic, @ptrCast(&g.wic)));
        const cap = c.D2D1_CAP_STYLE_ROUND;
        var props = c.D2D1_STROKE_STYLE_PROPERTIES{ .startCap = cap, .endCap = cap, .dashCap = cap, .lineJoin = c.D2D1_LINE_JOIN_ROUND, .miterLimit = 4, .dashStyle = c.D2D1_DASH_STYLE_SOLID, .dashOffset = 0 };
        const f = g.d2d.lpVtbl.*;
        try check(f.CreateStrokeStyle.?(g.d2d, &props, null, 0, @ptrCast(&g.round)));
        props.dashStyle = c.D2D1_DASH_STYLE_CUSTOM;
        const dashes = [_]f32{ 4, 4 };
        try check(f.CreateStrokeStyle.?(g.d2d, &props, &dashes, 2, @ptrCast(&g.dashed)));
        try g.loadFonts();
        return g;
    }

    fn loadFonts(g: *Gfx) !void {
        const f = g.dw.lpVtbl.*;
        const loader: *c.IDWriteFontFileLoader = @ptrCast(&Loader.loader);
        try check(f.RegisterFontFileLoader.?(g.dw, loader));
        var builder: *c.IDWriteFontSetBuilder = undefined;
        try check(f.CreateFontSetBuilder.?(g.dw, @ptrCast(&builder)));
        defer release(builder);
        var builder1: *FontSetBuilder1 = undefined;
        try check(builder.lpVtbl.*.QueryInterface.?(builder, @ptrCast(&FontSetBuilder1.iid), @ptrCast(&builder1)));
        defer release(builder1);
        for (0..files.len) |i| {
            var key: u32 = @intCast(i);
            var file: ?*c.IDWriteFontFile = null;
            try check(f.CreateCustomFontFileReference.?(g.dw, &key, 4, loader, @ptrCast(&file)));
            defer release(file.?);
            try check(builder1.vtbl.addFontFile(builder1, file));
        }
        var set: *c.IDWriteFontSet = undefined;
        try check(builder.lpVtbl.*.CreateFontSet.?(builder, @ptrCast(&set)));
        defer release(set);
        try check(f.CreateFontCollectionFromFontSet.?(g.dw, set, @ptrCast(&g.fonts)));
    }

    /// What Windows calls this family. It adds the size to some, like "DM Sans 14pt".
    pub fn familyName(g: *Gfx, family: [*:0]const u16, buf: *[100:0]u16) ![*:0]const u16 {
        const f = g.fonts.lpVtbl.*;
        for (0..f.GetFontFamilyCount.?(g.fonts)) |i| {
            var fam: *c.IDWriteFontFamily = undefined;
            try check(f.GetFontFamily.?(g.fonts, @intCast(i), @ptrCast(&fam)));
            defer release(fam);
            var names: *c.IDWriteLocalizedStrings = undefined;
            try check(fam.lpVtbl.*.GetFamilyNames.?(fam, @ptrCast(&names)));
            defer release(names);
            if (names.lpVtbl.*.GetString.?(names, 0, buf, buf.len) < 0) continue;
            if (std.mem.startsWith(u16, std.mem.sliceTo(buf, 0), std.mem.span(family))) return buf;
        }
        return error.FontMissing;
    }

    fn format(g: *Gfx, family: [*:0]const u16, weight: u16, size: f32) !*c.IDWriteTextFormat {
        const px: u64 = @intFromFloat(size * 64);
        const key = (@as(u64, @intCast(@intFromPtr(family) & 0xFFFFFFFF)) << 32) | (px << 10) | weight;
        if (g.formats.get(key)) |x| return x;
        var out: *c.IDWriteTextFormat = undefined;
        var name: [100:0]u16 = undefined;
        try check(g.dw.lpVtbl.*.CreateTextFormat.?(g.dw, try g.familyName(family, &name), g.fonts, weight, c.DWRITE_FONT_STYLE_NORMAL, c.DWRITE_FONT_STRETCH_NORMAL, size, w.L("en-us"), @ptrCast(&out)));
        try check(out.lpVtbl.*.SetWordWrapping.?(out, c.DWRITE_WORD_WRAPPING_NO_WRAP));
        try g.formats.put(g.a, key, out);
        return out;
    }

    fn make(g: *Gfx, f: *c.IDWriteTextFormat, text: []const u16, width: f32) !Layout {
        var out: *c.IDWriteTextLayout = undefined;
        try check(g.dw.lpVtbl.*.CreateTextLayout.?(g.dw, text.ptr, @intCast(text.len), f, width, 1e6, @ptrCast(&out)));
        return .{ .p = out };
    }

    /// Text on a page. Its first baseline is at `font.ascent * size` below the top, the others follow as on the tablet.
    /// With `wrap` it breaks at that width, which the tablet never does by itself.
    pub fn pageText(g: *Gfx, text: []const u16, font: Font, bold: bool, size: f32, wrap: ?f32) !Layout {
        const l = try g.make(try g.format(font.family, if (bold) font.bold else font.regular, size), text, wrap orelse 1e6);
        if (wrap != null) try check(l.p.lpVtbl.*.SetWordWrapping.?(l.p, c.DWRITE_WORD_WRAPPING_WRAP));
        try check(l.p.lpVtbl.*.SetLineSpacing.?(l.p, c.DWRITE_LINE_SPACING_METHOD_UNIFORM, font.lineHeight(size), font.ascent * size));
        return l;
    }

    pub fn uiText(g: *Gfx, text: []const u16, face: Face, weight: u16, size: f32, width: f32, wrap: bool) !Layout {
        const family = switch (face) {
            .title => w.L("Noto Serif"),
            .body => w.L("DM Sans"),
            .label => w.L("JetBrains Mono"),
        };
        const f = try g.format(family, weight, size);
        const l = try g.make(f, text, width);
        if (wrap) {
            _ = l.p.lpVtbl.*.SetWordWrapping.?(l.p, c.DWRITE_WORD_WRAPPING_WRAP);
        } else {
            const t = c.DWRITE_TRIMMING{ .granularity = c.DWRITE_TRIMMING_GRANULARITY_CHARACTER, .delimiter = 0, .delimiterCount = 0 };
            var sign: ?*c.IDWriteInlineObject = null;
            if (g.dw.lpVtbl.*.CreateEllipsisTrimmingSign.?(g.dw, f, @ptrCast(&sign)) >= 0) {
                _ = l.p.lpVtbl.*.SetTrimming.?(l.p, &t, sign);
                release(sign.?);
            }
        }
        return l;
    }

    /// A shape from SVG path data with M L H V C Z and c. The data has to live as long as the program.
    pub fn path(g: *Gfx, data: []const u8) !*c.ID2D1PathGeometry {
        const key = @intFromPtr(data.ptr);
        if (g.paths.get(key)) |p| return p;
        const b = try PathBuilder.begin(g);
        var it = std.mem.tokenizeAny(u8, try spaced(g.a, data), " ,");
        var cmd: u8 = 'M';
        var x: f32 = 0;
        var y: f32 = 0;
        var sx: f32 = 0;
        var sy: f32 = 0;
        var open = false;
        while (it.peek()) |t| {
            if (std.ascii.isAlphabetic(t[0])) {
                cmd = t[0];
                _ = it.next();
                if (cmd == 'Z') {
                    b.end(true);
                    open = false;
                    x = sx;
                    y = sy;
                    continue;
                }
            }
            const next = struct {
                fn f(i: anytype) !f32 {
                    return std.fmt.parseFloat(f32, i.next() orelse return error.BadPath);
                }
            }.f;
            switch (cmd) {
                'M' => {
                    if (open) b.end(false);
                    x = try next(&it);
                    y = try next(&it);
                    sx = x;
                    sy = y;
                    b.move(x, y);
                    open = true;
                    cmd = 'L';
                },
                'L', 'H', 'V' => {
                    if (cmd != 'V') x = try next(&it);
                    if (cmd != 'H') y = try next(&it);
                    b.line(x, y);
                },
                'C', 'c' => {
                    var p: [6]f32 = undefined;
                    for (&p, 0..) |*v, i| v.* = try next(&it) + if (cmd == 'c') (if (i % 2 == 0) x else y) else 0;
                    b.curve(p);
                    x = p[4];
                    y = p[5];
                },
                else => return error.BadPath,
            }
        }
        if (open) b.end(false);
        const out = try b.finish();
        try g.paths.put(g.a, key, out);
        return out;
    }

    fn spaced(a: Allocator, data: []const u8) ![]const u8 {
        var out = std.ArrayList(u8).init(a);
        for (data) |ch| {
            if (std.ascii.isAlphabetic(ch)) try out.appendSlice(&.{ ' ', ch, ' ' }) else if (ch == '-') try out.appendSlice(" -") else try out.append(ch);
        }
        return out.toOwnedSlice();
    }

    pub fn picture(g: *Gfx, rt: *c.ID2D1RenderTarget, bytes: []const u8) !*c.ID2D1Bitmap {
        const stream = w.SHCreateMemStream(bytes.ptr, @intCast(bytes.len)) orelse return error.BadPicture;
        defer release(stream);
        const f = g.wic.lpVtbl.*;
        var dec: *c.IWICBitmapDecoder = undefined;
        try check(f.CreateDecoderFromStream.?(g.wic, stream, null, c.WICDecodeMetadataCacheOnDemand, @ptrCast(&dec)));
        defer release(dec);
        var frame: *c.IWICBitmapFrameDecode = undefined;
        try check(dec.lpVtbl.*.GetFrame.?(dec, 0, @ptrCast(&frame)));
        defer release(frame);
        var conv: *c.IWICFormatConverter = undefined;
        try check(f.CreateFormatConverter.?(g.wic, @ptrCast(&conv)));
        defer release(conv);
        try check(conv.lpVtbl.*.Initialize.?(conv, @ptrCast(frame), @ptrCast(&pixel_format), c.WICBitmapDitherTypeNone, null, 0, c.WICBitmapPaletteTypeCustom));
        var out: *c.ID2D1Bitmap = undefined;
        try check(rt.lpVtbl.*.CreateBitmapFromWicBitmap.?(rt, @ptrCast(conv), null, @ptrCast(&out)));
        return out;
    }
};

pub const PathBuilder = struct {
    geo: *c.ID2D1PathGeometry,
    sink: *c.ID2D1GeometrySink,

    pub fn begin(g: *Gfx) !PathBuilder {
        var b: PathBuilder = undefined;
        try check(g.d2d.lpVtbl.*.CreatePathGeometry.?(g.d2d, @ptrCast(&b.geo)));
        try check(b.geo.lpVtbl.*.Open.?(b.geo, @ptrCast(&b.sink)));
        const s = b.simple();
        s.lpVtbl.*.SetFillMode.?(s, c.D2D1_FILL_MODE_WINDING);
        return b;
    }
    fn simple(b: PathBuilder) *c.ID2D1SimplifiedGeometrySink {
        return @ptrCast(b.sink);
    }
    pub fn move(b: PathBuilder, x: f32, y: f32) void {
        const s = b.simple();
        s.lpVtbl.*.BeginFigure.?(s, pt(x, y), c.D2D1_FIGURE_BEGIN_FILLED);
    }
    pub fn line(b: PathBuilder, x: f32, y: f32) void {
        b.sink.lpVtbl.*.AddLine.?(b.sink, pt(x, y));
    }
    pub fn quad(b: PathBuilder, x1: f32, y1: f32, x: f32, y: f32) void {
        const q = c.D2D1_QUADRATIC_BEZIER_SEGMENT{ .point1 = pt(x1, y1), .point2 = pt(x, y) };
        b.sink.lpVtbl.*.AddQuadraticBezier.?(b.sink, &q);
    }
    pub fn curve(b: PathBuilder, p: [6]f32) void {
        const q = c.D2D1_BEZIER_SEGMENT{ .point1 = pt(p[0], p[1]), .point2 = pt(p[2], p[3]), .point3 = pt(p[4], p[5]) };
        b.sink.lpVtbl.*.AddBezier.?(b.sink, &q);
    }
    pub fn end(b: PathBuilder, closed: bool) void {
        const s = b.simple();
        s.lpVtbl.*.EndFigure.?(s, if (closed) c.D2D1_FIGURE_END_CLOSED else c.D2D1_FIGURE_END_OPEN);
    }
    pub fn finish(b: PathBuilder) !*c.ID2D1PathGeometry {
        const s = b.simple();
        defer release(b.sink);
        try check(s.lpVtbl.*.Close.?(s));
        return b.geo;
    }
};

/// Something to draw on: the window, or the picture of a page.
pub const Canvas = struct {
    g: *Gfx,
    rt: *c.ID2D1RenderTarget,
    brush: *c.ID2D1SolidColorBrush,
    a: Allocator,

    fn ink(v: Canvas, color: Color) *c.ID2D1Brush {
        const col = d2color(color);
        v.brush.lpVtbl.*.SetColor.?(v.brush, &col);
        return @ptrCast(v.brush);
    }
    pub fn clear(v: Canvas, color: Color) void {
        const col = d2color(color);
        v.rt.lpVtbl.*.Clear.?(v.rt, &col);
    }
    pub fn transform(v: Canvas, scale: f32, dx: f32, dy: f32) void {
        const m = c.D2D1_MATRIX_3X2_F{ .unnamed_0 = .{ .unnamed_0 = .{ .m11 = scale, .m12 = 0, .m21 = 0, .m22 = scale, .dx = dx, .dy = dy } } };
        v.rt.lpVtbl.*.SetTransform.?(v.rt, &m);
    }
    pub fn clip(v: Canvas, r: Rect) void {
        const d = r.d2();
        v.rt.lpVtbl.*.PushAxisAlignedClip.?(v.rt, &d, c.D2D1_ANTIALIAS_MODE_PER_PRIMITIVE);
    }
    pub fn unclip(v: Canvas) void {
        v.rt.lpVtbl.*.PopAxisAlignedClip.?(v.rt);
    }
    pub fn fill(v: Canvas, r: Rect, color: Color) void {
        const d = r.d2();
        v.rt.lpVtbl.*.FillRectangle.?(v.rt, &d, v.ink(color));
    }
    pub fn fillRound(v: Canvas, r: Rect, radius: f32, color: Color) void {
        const d = c.D2D1_ROUNDED_RECT{ .rect = r.d2(), .radiusX = radius, .radiusY = radius };
        v.rt.lpVtbl.*.FillRoundedRectangle.?(v.rt, &d, v.ink(color));
    }
    pub fn frame(v: Canvas, r: Rect, radius: f32, color: Color, width: f32) void {
        const d = c.D2D1_ROUNDED_RECT{ .rect = r.d2(), .radiusX = radius, .radiusY = radius };
        v.rt.lpVtbl.*.DrawRoundedRectangle.?(v.rt, &d, v.ink(color), width, null);
    }
    pub fn dashedFrame(v: Canvas, r: Rect, radius: f32, color: Color, width: f32) void {
        const d = c.D2D1_ROUNDED_RECT{ .rect = r.d2(), .radiusX = radius, .radiusY = radius };
        v.rt.lpVtbl.*.DrawRoundedRectangle.?(v.rt, &d, v.ink(color), width, v.g.dashed);
    }
    pub fn line(v: Canvas, x1: f32, y1: f32, x2: f32, y2: f32, color: Color, width: f32) void {
        v.rt.lpVtbl.*.DrawLine.?(v.rt, pt(x1, y1), pt(x2, y2), v.ink(color), width, v.g.round);
    }
    pub fn oval(v: Canvas, x: f32, y: f32, rx: f32, ry: f32, color: Color, width: ?f32) void {
        const e = c.D2D1_ELLIPSE{ .point = pt(x, y), .radiusX = rx, .radiusY = ry };
        if (width) |s| v.rt.lpVtbl.*.DrawEllipse.?(v.rt, &e, v.ink(color), s, null) else v.rt.lpVtbl.*.FillEllipse.?(v.rt, &e, v.ink(color));
    }
    pub fn shape(v: Canvas, geo: anytype, color: Color, brush: ?*c.ID2D1Brush, width: ?f32) void {
        const g: *c.ID2D1Geometry = @ptrCast(geo);
        const b = brush orelse v.ink(color);
        if (width) |s| v.rt.lpVtbl.*.DrawGeometry.?(v.rt, g, b, s, v.g.round) else v.rt.lpVtbl.*.FillGeometry.?(v.rt, g, b, null);
    }
    pub fn layout(v: Canvas, l: Layout, x: f32, y: f32, color: Color, brush: ?*c.ID2D1Brush) void {
        v.rt.lpVtbl.*.DrawTextLayout.?(v.rt, pt(x, y), l.p, brush orelse v.ink(color), c.D2D1_DRAW_TEXT_OPTIONS_ENABLE_COLOR_FONT);
    }
    pub fn bitmap(v: Canvas, b: *c.ID2D1Bitmap, r: Rect) void {
        const d = r.d2();
        v.rt.lpVtbl.*.DrawBitmap.?(v.rt, b, &d, 1, c.D2D1_BITMAP_INTERPOLATION_MODE_LINEAR, null);
    }

    /// An icon from a drawing that is 24 units wide.
    pub fn icon(v: Canvas, data: []const u8, x: f32, y: f32, size: f32, color: Color) void {
        const p = v.g.path(data) catch return;
        v.transform(size / 24, x, y);
        v.shape(p, color, null, 1.8);
        v.transform(1, 0, 0);
    }

    pub const Style = struct { face: Face = .body, size: f32 = 14, weight: u16 = 400, at: Align = .left, wrap: bool = false };

    /// One line in the middle of the height of `r`, or with `wrap` several from the top. Returns the size it takes up.
    pub fn text(v: Canvas, r: Rect, words: []const u8, color: Color, s: Style) f32 {
        const wide = std.unicode.utf8ToUtf16LeAlloc(v.a, words) catch return 0;
        const l = v.g.uiText(wide, s.face, s.weight, s.size, @max(1, r.w), s.wrap) catch return 0;
        defer l.free();
        _ = l.p.lpVtbl.*.SetTextAlignment.?(l.p, switch (s.at) {
            .left => c.DWRITE_TEXT_ALIGNMENT_LEADING,
            .center => c.DWRITE_TEXT_ALIGNMENT_CENTER,
            .right => c.DWRITE_TEXT_ALIGNMENT_TRAILING,
        });
        const size = l.size();
        v.layout(l, r.x, if (s.wrap) r.y else r.y + (r.h - size.h) / 2, color, null);
        return if (s.wrap) size.h else @min(size.w, r.w);
    }
    pub fn textWidth(v: Canvas, words: []const u8, s: Style) f32 {
        const wide = std.unicode.utf8ToUtf16LeAlloc(v.a, words) catch return 0;
        const l = v.g.uiText(wide, s.face, s.weight, s.size, 1e5, false) catch return 0;
        defer l.free();
        return l.size().w;
    }
};
