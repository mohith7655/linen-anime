//! Draws a page as PageRenderer.kt does on the tablet, in the same order and with the same pens.
const std = @import("std");
const gfx = @import("gfx.zig");
const model = @import("model.zig");
const w = @import("win.zig");
const c = w.c;
const Rect = gfx.Rect;
const Canvas = gfx.Canvas;
const PathBuilder = gfx.PathBuilder;
const eql = std.mem.eql;

pub const Paper = struct { bg: u32, line: u32, ink: u32, margin: u32, edge: u32, dark: bool };

pub fn paper(id: []const u8) Paper {
    if (eql(u8, id, "white")) return .{ .bg = 0xFFFFFDF8, .line = 0xFFDAD1BC, .ink = 0xFF111111, .margin = 0x55EF8A8A, .edge = 0xFFDFD1B2, .dark = false };
    if (eql(u8, id, "cream")) return .{ .bg = 0xFFF6EFE0, .line = 0xFFDDD2BA, .ink = 0xFF1A1815, .margin = 0x55D97777, .edge = 0xFFDFD1B2, .dark = false };
    return .{ .bg = 0xFF151412, .line = 0xFF2B2823, .ink = 0xFFFFFBF0, .margin = 0x44C2414B, .edge = 0xFF3D342B, .dark = true };
}

fn argb(v: i64) u32 {
    return @truncate(@as(u64, @bitCast(v)));
}
fn withAlpha(color: u32, alpha: f32) u32 {
    return (color & 0xFFFFFF) | (@as(u32, @intFromFloat(std.math.clamp(alpha, 0, 1) * 255)) << 24);
}

/// The part of the page that is shown. An unlimited canvas shows everything that is on it.
pub fn viewport(g: *gfx.Gfx, a: std.mem.Allocator, content: model.Content, size: model.Size) Rect {
    const all = Rect{ .x = 0, .y = 0, .w = size.w, .h = size.h };
    if (!content.unlimitedCanvas) return all;
    const b = bounds(g, a, content) orelse return all;
    const p = b.inset(-72);
    if (p.x >= 0 and p.y >= 0 and p.x + p.w <= size.w and p.y + p.h <= size.h) return all;
    var vw = @max(size.w, p.w);
    var vh = @max(size.h, p.h);
    if (vw / vh > size.w / size.h) vh = vw * size.h / size.w else vw = vh * size.w / size.h;
    return .{ .x = p.x + (p.w - vw) / 2, .y = p.y + (p.h - vh) / 2, .w = vw, .h = vh };
}

/// The box around everything on the page.
pub fn bounds(g: *gfx.Gfx, a: std.mem.Allocator, content: model.Content) ?Rect {
    var x0: f32 = std.math.floatMax(f32);
    var y0 = x0;
    var x1 = -x0;
    var y1 = -x0;
    const B = struct {
        fn add(l: *f32, t: *f32, r: *f32, b: *f32, box: Rect) void {
            l.* = @min(l.*, box.x);
            t.* = @min(t.*, box.y);
            r.* = @max(r.*, box.x + box.w);
            b.* = @max(b.*, box.y + box.h);
        }
    };
    for (content.strokes) |s| for (s.points) |p| {
        const d = s.width * 0.6;
        B.add(&x0, &y0, &x1, &y1, .{ .x = p.x - d, .y = p.y - d, .w = 2 * d, .h = 2 * d });
    };
    for (content.texts) |t| if (t.text.len > 0) B.add(&x0, &y0, &x1, &y1, textBox(g, a, t));
    for (content.shapes) |s| B.add(&x0, &y0, &x1, &y1, shapeBox(s).inset(-s.strokeWidth));
    for (content.images) |i| B.add(&x0, &y0, &x1, &y1, .{ .x = i.x, .y = i.y, .w = i.width, .h = i.height });
    return if (x1 < x0) null else .{ .x = x0, .y = y0, .w = x1 - x0, .h = y1 - y0 };
}

pub fn textSize(t: model.Text) f32 {
    return std.math.clamp(t.fontSize, 14, 240);
}

pub fn textBox(g: *gfx.Gfx, a: std.mem.Allocator, t: model.Text) Rect {
    const font = gfx.pageFont(t.fontId);
    const size = textSize(t);
    const top = t.baselineY - font.ascent * size;
    const wide = std.unicode.utf8ToUtf16LeAlloc(a, t.text) catch return .{ .x = t.x, .y = top, .w = 24, .h = size };
    const l = g.pageText(wide, font, t.bold, size, null) catch return .{ .x = t.x, .y = top, .w = 24, .h = size };
    defer l.free();
    const lines: f32 = @floatFromInt(std.mem.count(u8, t.text, "\n"));
    return .{ .x = t.x, .y = top, .w = @max(24, l.size().w), .h = (font.ascent + font.descent) * size + lines * font.lineHeight(size) };
}

fn shapeBox(s: model.Shape) Rect {
    return .{ .x = @min(s.left, s.right), .y = @min(s.top, s.bottom), .w = @abs(s.right - s.left), .h = @abs(s.bottom - s.top) };
}

pub fn background(v: Canvas, shown: Rect, template: []const u8, p: Paper, unlimited: bool) void {
    v.fill(shown, p.bg);
    // Lines on an edge belong to the part on the other side of it as well
    const r = if (unlimited) shown.inset(-6) else shown;
    const right = r.x + r.w;
    const bottom = r.y + r.h;
    const many = @max(r.w, r.h);
    if (eql(u8, template, "grid")) {
        const step: f32 = if (many / 48 > 220) 192 else 48;
        var x = (@floor(r.x / step) + 1) * step;
        while (x < right) : (x += step) v.line(x, r.y, x, bottom, p.line, 1.4);
        var y = (@floor(r.y / step) + 1) * step;
        while (y < bottom) : (y += step) v.line(r.x, y, right, y, p.line, 1.4);
    } else if (eql(u8, template, "lined")) {
        const step: f32 = if (many / 56 > 220) 224 else 56;
        var y = if (unlimited) (@floor(r.y / step) + 1) * step else 112;
        while (y < bottom - @as(f32, if (unlimited) 0 else 28)) : (y += step) {
            if (unlimited) v.line(r.x, y, right, y, p.line, 1.4) else v.line(36, y, right - 36, y, p.line, 1.4);
        }
        if (!unlimited) v.line(128, 0, 128, bottom, p.margin, 1.8);
    } else if (eql(u8, template, "dotted")) {
        const step: f32 = if (many / 44 > 180) 88 else 44;
        var y = (@floor(r.y / step) + 1) * step;
        while (y < bottom) : (y += step) {
            var x = (@floor(r.x / step) + 1) * step;
            while (x < right) : (x += step) v.oval(x, y, 2.2, 2.2, p.line, null);
        }
    }
}

/// Everything on a page in page units. `hide` is a text that is being typed and drawn by the editor.
pub fn page(v: Canvas, view: Rect, size: model.Size, template: []const u8, paper_id: []const u8, content: model.Content, hide: ?[]const u8) void {
    const p = paper(paper_id);
    background(v, view, template, p, content.unlimitedCanvas);
    const rainbow = rainbowBrush(v, p.dark);
    defer if (rainbow) |r| gfx.release(r);
    for (content.images) |img| image(v, img);
    for (content.strokes) |s| if (eql(u8, s.tool, "HIGHLIGHTER") and near(s, view)) stroke(v, s, rainbow);
    for (content.shapes) |s| shape(v, s);
    for (content.strokes) |s| if (!eql(u8, s.tool, "HIGHLIGHTER") and near(s, view)) stroke(v, s, rainbow);
    for (content.texts) |t| {
        if (hide) |h| if (eql(u8, h, t.id)) continue;
        text(v, t, rainbow);
    }
    _ = size;
}

fn image(v: Canvas, img: model.Image) void {
    const dec = std.base64.standard.decoderWithIgnore(" \r\n");
    const buf = v.a.alloc(u8, dec.calcSizeUpperBound(img.jpegBase64.len) catch return) catch return;
    const n = dec.decode(buf, img.jpegBase64) catch return;
    const b = v.g.picture(v.rt, buf[0..n]) catch return;
    defer gfx.release(b);
    v.bitmap(b, .{ .x = img.x, .y = img.y, .w = img.width, .h = img.height });
}

/// The colors belong to the page and not to each stroke, so that a word is one rainbow.
pub fn rainbowBrush(v: Canvas, dark: bool) ?*c.ID2D1Brush {
    const on_dark = [_]u32{ 0xFFFF6B7A, 0xFFFFB03A, 0xFFFFE066, 0xFF4ADE80, 0xFF38BDF8, 0xFFA78BFA, 0xFFF472B6, 0xFFFF6B7A };
    const on_light = [_]u32{ 0xFFF43F5E, 0xFFEA6A00, 0xFF0E9F6E, 0xFF0E8FD6, 0xFF8B5CF6, 0xFFDB2E94, 0xFFF43F5E };
    const colors: []const u32 = if (dark) &on_dark else &on_light;
    var stops: [8]c.D2D1_GRADIENT_STOP = undefined;
    for (colors, 0..) |col, i| stops[i] = .{ .position = @as(f32, @floatFromInt(i)) / @as(f32, @floatFromInt(colors.len - 1)), .color = gfx.d2color(col) };
    const f = v.rt.lpVtbl.*;
    var list: *c.ID2D1GradientStopCollection = undefined;
    if (f.CreateGradientStopCollection.?(v.rt, &stops, @intCast(colors.len), c.D2D1_GAMMA_2_2, c.D2D1_EXTEND_MODE_WRAP, @ptrCast(&list)) < 0) return null;
    defer gfx.release(list);
    const len = 1 + 0.35 * 0.35;
    const props = c.D2D1_LINEAR_GRADIENT_BRUSH_PROPERTIES{ .startPoint = gfx.pt(0, 0), .endPoint = gfx.pt(340.0 / len, 119.0 / len) };
    var out: *c.ID2D1LinearGradientBrush = undefined;
    if (f.CreateLinearGradientBrush.?(v.rt, &props, null, list, @ptrCast(&out)) < 0) return null;
    return @ptrCast(out);
}

/// Whether any of it can be in this part of the page.
fn near(s: model.Stroke, view: Rect) bool {
    var x0: f32 = std.math.floatMax(f32);
    var y0 = x0;
    var x1 = -x0;
    var y1 = -x0;
    for (s.points) |p| {
        x0 = @min(x0, p.x);
        y0 = @min(y0, p.y);
        x1 = @max(x1, p.x);
        y1 = @max(y1, p.y);
    }
    const m = s.width * 3 + 8;
    return x1 + m >= view.x and y1 + m >= view.y and x0 - m <= view.x + view.w and y0 - m <= view.y + view.h;
}

fn stroke(v: Canvas, s: model.Stroke, rainbow: ?*c.ID2D1Brush) void {
    strokeOrFail(v, s, rainbow) catch {};
}

fn strokeOrFail(v: Canvas, s: model.Stroke, rainbow: ?*c.ID2D1Brush) !void {
    const pts = s.points;
    if (pts.len == 0) return;
    const alpha = std.math.clamp(s.alpha, 0.05, 1);
    const color = argb(s.colorArgb);
    const is_rainbow = eql(u8, s.tool, "AI_PEN") or eql(u8, s.tool, "RAINBOW");
    const brush = if (is_rainbow) rainbow else null;
    if (brush) |b| b.lpVtbl.*.SetOpacity.?(b, alpha);
    if (pts.len == 1) {
        const r = @max(1.2, s.width * 0.55);
        return v.oval(pts[0].x, pts[0].y, r, r, withAlpha(color, alpha), null);
    }
    const is_brush = eql(u8, s.tool, "BRUSH");
    if (is_brush or eql(u8, s.tool, "FOUNTAIN")) return widths(v, s, color, alpha, is_brush);
    if (eql(u8, s.tool, "HIGHLIGHTER")) {
        const b = try PathBuilder.begin(v.g);
        const half = s.width * 0.52;
        const dx = half * 0.34;
        const dy = -half * 0.94;
        for (pts[0 .. pts.len - 1], pts[1..]) |p, q| {
            b.move(p.x + dx, p.y + dy);
            b.line(q.x + dx, q.y + dy);
            b.line(q.x - dx, q.y - dy);
            b.line(p.x - dx, p.y - dy);
            b.end(true);
        }
        const g = try b.finish();
        defer gfx.release(g);
        return v.shape(g, withAlpha(color, @max(alpha * 0.92, 22.0 / 255.0)), null, null);
    }
    const b = try PathBuilder.begin(v.g);
    b.move(pts[0].x, pts[0].y);
    var tilt = pts[0].tilt;
    for (pts[0 .. pts.len - 1], pts[1..]) |p, q| {
        b.quad(p.x, p.y, (p.x + q.x) / 2, (p.y + q.y) / 2);
        tilt += q.tilt;
    }
    b.line(pts[pts.len - 1].x, pts[pts.len - 1].y);
    b.end(false);
    const g = try b.finish();
    defer gfx.release(g);
    if (!eql(u8, s.tool, "PENCIL")) return v.shape(g, withAlpha(color, alpha), brush, s.width);

    // Lead: the line, and two fainter ones beside it for the grain
    tilt = std.math.clamp(tilt / @as(f32, @floatFromInt(pts.len)), 0, 1.1);
    const flat = std.math.clamp((tilt - 0.18) / 0.85, 0, 1);
    const wide = s.width * (1 + flat * 2.1);
    v.shape(g, withAlpha(color, std.math.clamp(alpha * (0.86 - flat * 0.34), 0.086, 0.92)), null, wide);
    var old: c.D2D1_MATRIX_3X2_F = undefined;
    v.rt.lpVtbl.*.GetTransform.?(v.rt, &old);
    defer v.rt.lpVtbl.*.SetTransform.?(v.rt, &old);
    shifted(v, old, 0.9 + flat * 1.6, 0.7 + flat * 1.2);
    v.shape(g, withAlpha(color, std.math.clamp(alpha * (0.28 + flat * 0.22), 0.055, 0.51)), null, wide * 1.45);
    shifted(v, old, -0.7, -0.5);
    v.shape(g, withAlpha(color, std.math.clamp(alpha * 0.2, 0.04, 0.31)), null, @max(1, wide * 0.65));
}

fn shifted(v: Canvas, m: c.D2D1_MATRIX_3X2_F, dx: f32, dy: f32) void {
    const s = m.unnamed_0.unnamed_0.m11;
    v.transform(s, m.unnamed_0.unnamed_0.dx + dx * s, m.unnamed_0.unnamed_0.dy + dy * s);
}

/// Fountain pen and brush: lines that get wider with pressure and thinner with speed.
fn widths(v: Canvas, s: model.Stroke, color: u32, alpha: f32, is_brush: bool) !void {
    const pts = s.points;
    var b: ?PathBuilder = null;
    var now: f32 = -1;
    var x = pts[0].x;
    var y = pts[0].y;
    for (pts[0 .. pts.len - 1], pts[1..]) |p, q| {
        const pressure = std.math.clamp((p.pressure + q.pressure) / 2, 0.08, 1);
        const dist = std.math.hypot(q.x - p.x, q.y - p.y);
        const width = if (is_brush)
            @max(1.2, s.width * (0.45 + 1.55 * pressure) * (1 - std.math.clamp(dist / 48, 0, 0.28)))
        else
            @max(0.75, s.width * (0.42 + 1.18 * pressure) * (1 - std.math.clamp(dist / 38, 0, 0.38)));
        if (b == null or @abs(width - now) > @max(0.18, now * 0.055)) {
            if (b) |old| try run(v, old, color, alpha, now, is_brush);
            b = try PathBuilder.begin(v.g);
            b.?.move(x, y);
            now = width;
        }
        x = (p.x + q.x) / 2;
        y = (p.y + q.y) / 2;
        b.?.quad(p.x, p.y, x, y);
    }
    b.?.line(pts[pts.len - 1].x, pts[pts.len - 1].y);
    try run(v, b.?, color, alpha, now, is_brush);
}

fn run(v: Canvas, b: PathBuilder, color: u32, alpha: f32, width: f32, is_brush: bool) !void {
    b.end(false);
    const g = try b.finish();
    defer gfx.release(g);
    if (is_brush) {
        v.shape(g, withAlpha(color, std.math.clamp(alpha * 0.24, 0.04, 0.353)), null, width * 1.48);
        v.shape(g, withAlpha(color, std.math.clamp(alpha * 0.72, 0.094, 0.824)), null, width * 0.88);
    } else v.shape(g, withAlpha(color, alpha), null, width);
}

fn shape(v: Canvas, s: model.Shape) void {
    const color = withAlpha(argb(s.strokeColorArgb), std.math.clamp(s.alpha, 0.1, 1));
    const r = shapeBox(s);
    const wd = s.strokeWidth;
    if (eql(u8, s.kind, "rounded_rect")) return v.frame(r, 20, color, wd);
    if (eql(u8, s.kind, "circle")) return v.oval(r.x + r.w / 2, r.y + r.h / 2, r.w / 2, r.h / 2, color, wd);
    const arrow = eql(u8, s.kind, "arrow");
    if (arrow or eql(u8, s.kind, "line")) {
        v.line(s.left, s.top, s.right, s.bottom, color, wd);
        if (!arrow) return;
        const angle = std.math.atan2(s.bottom - s.top, s.right - s.left);
        const len = std.math.clamp(wd * 5.2, 16, 34);
        for ([_]f32{ angle + std.math.pi * 0.82, angle - std.math.pi * 0.82 }) |d| v.line(s.right, s.bottom, s.right + @cos(d) * len, s.bottom + @sin(d) * len, color, wd);
        return;
    }
    if (eql(u8, s.kind, "triangle")) {
        const b = PathBuilder.begin(v.g) catch return;
        b.move(r.x + r.w / 2, r.y);
        b.line(r.x + r.w, r.y + r.h);
        b.line(r.x, r.y + r.h);
        b.end(true);
        const g = b.finish() catch return;
        defer gfx.release(g);
        return v.shape(g, color, null, wd);
    }
    v.frame(r, 0, color, wd);
}

fn text(v: Canvas, t: model.Text, rainbow: ?*c.ID2D1Brush) void {
    if (t.text.len == 0) return;
    const font = gfx.pageFont(t.fontId);
    const size = textSize(t);
    const wide = std.unicode.utf8ToUtf16LeAlloc(v.a, t.text) catch return;
    const l = v.g.pageText(wide, font, t.bold, size, null) catch return;
    defer l.free();
    const alpha = std.math.clamp(t.alpha, 0.1, 1);
    const brush = if (t.rainbow) rainbow else null;
    if (brush) |b| b.lpVtbl.*.SetOpacity.?(b, alpha);
    const mask = if (t.eraserPaths.len > 0) eraserMask(v, t) catch null else null;
    if (mask) |m| {
        const id = c.D2D1_MATRIX_3X2_F{ .unnamed_0 = .{ .unnamed_0 = .{ .m11 = 1, .m12 = 0, .m21 = 0, .m22 = 1, .dx = 0, .dy = 0 } } };
        const big = Rect{ .x = -1e6, .y = -1e6, .w = 2e6, .h = 2e6 };
        const params = c.D2D1_LAYER_PARAMETERS{ .contentBounds = big.d2(), .geometricMask = m, .maskAntialiasMode = c.D2D1_ANTIALIAS_MODE_PER_PRIMITIVE, .maskTransform = id, .opacity = 1, .opacityBrush = null, .layerOptions = c.D2D1_LAYER_OPTIONS_NONE };
        var layer: *c.ID2D1Layer = undefined;
        if (v.rt.lpVtbl.*.CreateLayer.?(v.rt, null, @ptrCast(&layer)) >= 0) {
            v.rt.lpVtbl.*.PushLayer.?(v.rt, &params, layer);
            v.layout(l, t.x, t.baselineY - font.ascent * size, withAlpha(argb(t.colorArgb), alpha), brush);
            v.rt.lpVtbl.*.PopLayer.?(v.rt);
            gfx.release(layer);
        }
        gfx.release(m);
    } else v.layout(l, t.x, t.baselineY - font.ascent * size, withAlpha(argb(t.colorArgb), alpha), brush);
}

/// All of the text except where the eraser went.
fn eraserMask(v: Canvas, t: model.Text) !*c.ID2D1Geometry {
    const f = v.g.d2d.lpVtbl.*;
    const box = textBox(v.g, v.a, t).inset(-12).d2();
    var rect: *c.ID2D1RectangleGeometry = undefined;
    try w.check(f.CreateRectangleGeometry.?(v.g.d2d, &box, @ptrCast(&rect)));
    var left: *c.ID2D1Geometry = @ptrCast(rect);
    errdefer gfx.release(left);
    for (t.eraserPaths) |e| {
        const n = @min(e.xs.len, e.ys.len);
        if (n == 0) continue;
        const b = try PathBuilder.begin(v.g);
        b.move(e.xs[0], e.ys[0]);
        for (e.xs[1..n], e.ys[1..n]) |x, y| b.line(x, y);
        if (n == 1) b.line(e.xs[0] + 0.1, e.ys[0]);
        b.end(false);
        const line = try b.finish();
        defer gfx.release(line);
        const thick = try PathBuilder.begin(v.g);
        const lg: *c.ID2D1Geometry = @ptrCast(line);
        try w.check(lg.lpVtbl.*.Widen.?(lg, e.radius * 2, v.g.round, null, 0.25, @ptrCast(thick.sink)));
        const hole = try thick.finish();
        defer gfx.release(hole);
        const rest = try PathBuilder.begin(v.g);
        try w.check(left.lpVtbl.*.CombineWithGeometry.?(left, @ptrCast(hole), c.D2D1_COMBINE_MODE_EXCLUDE, null, 0.25, @ptrCast(rest.sink)));
        const next = try rest.finish();
        gfx.release(left);
        left = @ptrCast(next);
    }
    return left;
}
