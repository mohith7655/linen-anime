//! Linen Anime for Windows: the window, and what happens in it.
//!
//! The window is painted anew after every change. While painting, everything that can be clicked is noted down together with
//! what it does (`zones`), and a click looks there.
const std = @import("std");
const w = @import("win.zig");
const c = w.c;
const gfx = @import("gfx.zig");
const model = @import("model.zig");
const render = @import("render.zig");
const edits = @import("edit.zig");
const google = @import("google.zig");
const Store = @import("store.zig").Store;
const worker = @import("worker.zig");
const Rect = gfx.Rect;
const Canvas = gfx.Canvas;
const Color = gfx.Color;
const Allocator = std.mem.Allocator;
const eql = std.mem.eql;
const gpa = std.heap.smp_allocator;

const WM_NEWS = c.WM_APP + 1;
const timer_save = 1;
const timer_push = 2;
const timer_sync = 3;
const timer_blink = 4;

// ---------------------------------------------------------------- looks, from SuminekoColors.kt

const Theme = struct { bg: Color, bar: Color, card: Color, border: Color, line: Color, text: Color, soft: Color, muted: Color, accent: Color, accent_soft: Color, on_accent: Color, good: Color, danger: Color, shadow: Color };
const day = Theme{ .bg = 0xFFF6EFDF, .bar = 0xFFEDE2CA, .card = 0xFFFDF9EF, .border = 0xFF2B2420, .line = 0xFFDFD1B2, .text = 0xFF2B2420, .soft = 0xFF51463E, .muted = 0xFF6E6153, .accent = 0xFF8A5A36, .accent_soft = 0xFFEBD9BD, .on_accent = 0xFFFDF9EF, .good = 0xFF5F6944, .danger = 0xFF9A4A3C, .shadow = 0x242B2420 };
const night = Theme{ .bg = 0xFF1C1713, .bar = 0xFF28211C, .card = 0xFF28211C, .border = 0xFFF3EAD7, .line = 0xFF3D342B, .text = 0xFFF3EAD7, .soft = 0xFFB8AB95, .muted = 0xFFB8AB95, .accent = 0xFFD6A576, .accent_soft = 0xFF3A2D21, .on_accent = 0xFF1C1713, .good = 0xFFA3AD83, .danger = 0xFFD8968A, .shadow = 0x73000000 };

const icons = struct {
    const back = "M19 12 H5 M11 6 L5 12 L11 18";
    const plus = "M12 5 V19 M5 12 H19";
    const minus = "M5 12 H19";
    const undo = "M9 14 L4 9 L9 4 M4 9 H14 C17.5 9 20 11.5 20 14.5 C20 18 17.5 20 14 20 H11";
    const redo = "M15 14 L20 9 L15 4 M20 9 H10 C6.5 9 4 11.5 4 14.5 C4 18 6.5 20 10 20 H13";
    const search = "M11 4 C7.1 4 4 7.1 4 11 C4 14.9 7.1 18 11 18 C14.9 18 18 14.9 18 11 C18 7.1 14.9 4 11 4 Z M16 16 L21 21";
    const moon = "M20 14 C19 17.5 16 20 12 20 C7.5 20 4 16.5 4 12 C4 8 6.5 5 10 4 C8 9.5 13 16 20 14 Z";
    const sun = "M12 8 C9.8 8 8 9.8 8 12 C8 14.2 9.8 16 12 16 C14.2 16 16 14.2 16 12 C16 9.8 14.2 8 12 8 Z M12 2.5 V4.5 M12 19.5 V21.5 M2.5 12 H4.5 M19.5 12 H21.5 M5.3 5.3 L6.7 6.7 M17.3 17.3 L18.7 18.7 M5.3 18.7 L6.7 17.3 M17.3 6.7 L18.7 5.3";
    const trash = "M4 7 H20 M9 7 V4 H15 V7 M6 7 L7 20 H17 L18 7 M10 11 V16 M14 11 V16";
    const pen = "M4 20 L5 15 L16 4 L20 8 L9 19 Z M14 6 L18 10";
    const sidebar = "M4 5 H20 V19 H4 Z M9 5 V19";
    const sync = "M20 11 C19 7 16 4.5 12 4.5 C8.5 4.5 6 6.5 4.5 9 M4 13 C5 17 8 19.5 12 19.5 C15.5 19.5 18 17.5 19.5 15 M4 4 V9 H9 M20 20 V15 H15";
    const person = "M12 4 C9.8 4 8 5.8 8 8 C8 10.2 9.8 12 12 12 C14.2 12 16 10.2 16 8 C16 5.8 14.2 4 12 4 Z M4 20 C4 16.5 7.5 15 12 15 C16.5 15 20 16.5 20 20";
    const down = "M7 10 L12 15 L17 10";
    const bolt = "M13 3 L5 14 H11 L10 21 L19 10 H13 Z";
    const move = "M12 4 V20 M4 12 H20 M12 4 L9.5 6.5 M12 4 L14.5 6.5 M12 20 L9.5 17.5 M12 20 L14.5 17.5 M4 12 L6.5 9.5 M4 12 L6.5 14.5 M20 12 L17.5 9.5 M20 12 L17.5 14.5";
    const expand = "M14.5 4 H20 V9.5 M20 4 L13.2 10.8 M9.5 20 H4 V14.5 M4 20 L10.8 13.2";
    const collapse = "M19.5 10 H14 V4.5 M14 10 L20.5 3.5 M4.5 14 H10 V19.5 M10 14 L3.5 20.5";
    const note = "M6 3 H18 V21 H6 Z M9 8 H15 M9 12 H15 M9 16 H12";
    const book = "M6 4 H19 V20 H6 C4.9 20 4 19.1 4 18 V6 C4 4.9 4.9 4 6 4 Z M8 4 V20";
    const school = "M2 9 L12 4 L22 9 L12 14 Z M6 11.5 V16 C8 18.5 16 18.5 18 16 V11.5";
    const bulb = "M9 18 H15 M10 21 H14 M9 15 C7 13.5 6 11.5 6 9.5 C6 6 8.7 3.5 12 3.5 C15.3 3.5 18 6 18 9.5 C18 11.5 17 13.5 15 15 V18 H9 Z";
    const work = "M4 8 H20 V19 H4 Z M9 8 V5 H15 V8 M4 13 H20";
    const star = "M12 3.5 L14.6 9 L20.5 9.7 L16.1 13.8 L17.3 19.7 L12 16.7 L6.7 19.7 L7.9 13.8 L3.5 9.7 L9.4 9 Z";
    const science = "M9 3.5 H15 M10 3.5 V9 L4.5 19 C4.2 20 4.8 20.5 5.5 20.5 H18.5 C19.2 20.5 19.8 20 19.5 19 L14 9 V3.5 M7.5 14.5 H16.5";
    const globe = "M12 3.5 C7.3 3.5 3.5 7.3 3.5 12 C3.5 16.7 7.3 20.5 12 20.5 C16.7 20.5 20.5 16.7 20.5 12 C20.5 7.3 16.7 3.5 12 3.5 Z M3.5 12 H20.5 M12 3.5 C8 8 8 16 12 20.5 C16 16 16 8 12 3.5";
    fn cover(id: []const u8) []const u8 {
        for (model.cover_icons, [_][]const u8{ book, pen, school, bulb, work, star, science, globe }) |n, i| if (eql(u8, n, id)) return i;
        return book;
    }
};

const cat = struct {
    const head = "M34 52 C33 45 34 36 36 29 L46 37 C51 35.5 57 35.5 62 37 L72 29 C74 36 75 45 74 52 C74 64 65 70 54 70 C43 70 34 64 34 52 Z";
    const tail = "M35 76 C46 79 60 78 68 73 C71 70 71 66 74 66 C77 67 76 72 71 76.5 C62 83.5 45 83 35 76 Z";
    const blush = "M37.6 33.5 L43.6 38.6 L37.3 42.5 Z M70.4 33.5 L64.4 38.6 L70.7 42.5 Z M51.6 58.6 H56.4 L54 61.4 Z";
    const mouth = "M54 61.4 c-0.8 2.8 -4.2 3 -5.4 0.8 M54 61.4 c0.8 2.8 4.2 3 5.4 0.8";
};

const cover_colors = [_][]const u8{ "#1E3A8A", "#065F46", "#7F1D1D", "#4C1D95", "#9A3412", "#1F2937", "#18181B", "#D6C7B2" };

/// The inks of LinenInks.kt: main notes, headings, highlights, and then its palettes.
fn inksFor(paper: []const u8) []const u32 {
    if (eql(u8, paper, "white")) return &.{ 0xFF163A70, 0xFF0F5E36, 0xFFD32F2F, 0xFF1A1A1A, 0xFF1B3F73, 0xFFC4262E, 0xFF6B747E, 0xFF2A4FAE, 0xFF1C8089, 0xFF4E3223, 0xFF61703A, 0xFFC5622A, 0xFF3A3D40, 0xFF5E3A80, 0xFFC8447A };
    if (eql(u8, paper, "cream")) return &.{ 0xFF432818, 0xFF23532A, 0xFF801830, 0xFF5A3A28, 0xFF1F3B66, 0xFF7E1F3A, 0xFF474747, 0xFF66703B, 0xFFB9532F, 0xFF26211F, 0xFF5F83A3, 0xFFB98724, 0xFF452A22, 0xFF5B2A5E, 0xFF96402A };
    return &.{ 0xFFFFFFFF, 0xFFFFE57F, 0xFFFF3D9A, 0xFFF5E8C8, 0xFF3CCBEF, 0xFFB4EE3C, 0xFFC6B2EA, 0xFFF7A1A8, 0xFFB4B7BA, 0xFFD4AE55, 0xFFD9978A, 0xFFC9CCCB, 0xFF8FD6B4, 0xFF86C5EE, 0xFF9A9A9F };
}

// ---------------------------------------------------------------- state

const Settings = struct { dark: bool = false, sidebar: bool = true, font: []const u8 = "caveat", bold: bool = false, ink: usize = 0, zoom: f32 = 1, profile: []const u8 = "main", width: i32 = 1280, height: i32 = 860, x: ?i32 = null, y: ?i32 = null, maximized: bool = false };

const NewKind = enum { note, canvas, book };

const Action = union(enum) {
    none,
    open_note: []const u8,
    open_book: []const u8,
    tab: u8,
    theme,
    sync,
    account,
    profiles,
    profile: []const u8,
    create: NewKind,
    quick,
    delete_note: []const u8,
    delete_book: []const u8,
    rename_book: []const u8,
    // Editor
    back,
    rename,
    undo,
    redo,
    fonts,
    font: []const u8,
    bold,
    size: f32,
    inks,
    ink: usize,
    zoom: f32,
    sidebar,
    add_page,
    add_canvas,
    maximize: []const u8,
    leave_full,
    delete_page: []const u8,
    go_page: usize,
    grab_text,
    delete_text,
    // Dialogs
    field: usize,
    pick_paper: usize,
    pick_template: usize,
    pick_cover: usize,
    confirm,
    cancel,
    google,
    firebase_console,
    password_link,
    register,
    sign_out,
};

const Zone = struct { r: Rect, action: Action };

const Dialog = union(enum) {
    none,
    account: struct { create: bool = false },
    create: struct { kind: NewKind, template: usize = 3, paper: usize = 0, cover: usize = 1 },
    rename_note,
    rename_book: []const u8,
    delete_note: []const u8,
    delete_book: []const u8,
    delete_page: []const u8,
};

const Popover = enum { none, fonts, inks, profiles };

/// A page in the editor, with everything it needs in memory of its own.
const Leaf = struct {
    arena: *std.heap.ArenaAllocator,
    page: model.Page,
    content: model.Content,
    size: model.Size,
    /// What is shown of it among the other pages, and at the moment.
    home: Rect,
    view: Rect,
    /// Where it was painted last.
    box: Rect = .{ .x = 0, .y = 0, .w = 1, .h = 1 },

    fn scale(l: Leaf) f32 {
        return l.box.w / l.view.w;
    }
    fn toPage(l: Leaf, x: f32, y: f32) struct { x: f32, y: f32 } {
        return .{ .x = (x - l.box.x) / l.scale() + l.view.x, .y = (y - l.box.y) / l.scale() + l.view.y };
    }
};

const Typing = struct {
    page_id: []const u8,
    /// The text as it was last stored. Its place, font and color are those of now.
    item: model.Text,
    edit: edits.Edit,
    dirty: bool = false,
    /// How wide lines may get.
    width: f32,
};

const Undo = struct { page_id: []const u8, text_id: []const u8, before: ?[]const u8, after: ?[]const u8 };

/// The picture of a page at one size.
const Picture = struct { key: u64, stamp: u64, rt: *c.ID2D1BitmapRenderTarget, bitmap: *c.ID2D1Bitmap, used: u64, bytes: usize };

const Doc = struct {
    arena: std.heap.ArenaAllocator,
    note: model.NoteMeta,
    leaves: std.ArrayListUnmanaged(Leaf) = .{},
    scroll: f32 = 0,
    /// Only while the page is wider than the window.
    side_shift: f32 = 0,
    height: f32 = 0,
    side_scroll: f32 = 0,
    side_height: f32 = 0,
    current: usize = 0,
    /// The unlimited canvas that has the whole window, what is at its top left corner, and how large a page unit is.
    full: ?[]const u8 = null,
    pan_x: f32 = 0,
    pan_y: f32 = 0,
    full_scale: f32 = 1,
    typing: ?Typing = null,
    undo: std.ArrayListUnmanaged(Undo) = .{},
    redo: std.ArrayListUnmanaged(Undo) = .{},
    revision: u32 = 0,
    unsent: bool = false,
};

const Drag = union(enum) { none, select, field, text: struct { dx: f32, dy: f32 }, pan: struct { mx: f32, my: f32, x: f32, y: f32, moved: bool = false } };

const App = struct {
    hwnd: c.HWND = null,
    g: gfx.Gfx,
    rt: ?*c.ID2D1HwndRenderTarget = null,
    brush: ?*c.ID2D1SolidColorBrush = null,
    root: std.fs.Dir,
    store: Store,
    work: worker.Worker,
    set: Settings = .{},
    frame: std.heap.ArenaAllocator,
    t: Theme = day,
    scale: f32 = 1,
    vw: f32 = 0,
    vh: f32 = 0,
    zones: std.ArrayListUnmanaged(Zone) = .{},
    mx: f32 = -1,
    my: f32 = -1,
    /// What the button went down on, with a copy of its id, because a sync can replace the notes before it goes up.
    pressed: ?Zone = null,
    pressed_id: [300]u8 = undefined,
    drag: Drag = .none,
    caret_on: bool = true,
    pictures: std.ArrayListUnmanaged(Picture) = .{},
    clock: u64 = 0,
    again: bool = false,

    // Library
    lib: std.heap.ArenaAllocator,
    lib_revision: u32 = 0,
    notes: []model.NoteMeta = &.{},
    books: []model.NotebookMeta = &.{},
    profiles: []model.Profile = &.{},
    tab: u8 = 0,
    lib_scroll: f32 = 0,
    lib_height: f32 = 0,

    doc: ?*Doc = null,
    dialog: Dialog = .none,
    popover: Popover = .none,
    popover_at: Rect = .{ .x = 0, .y = 0, .w = 0, .h = 0 },
    /// 0 is the search field, 1 and 2 are those of a dialog.
    fields: [3]edits.Edit,
    field_boxes: [3]Rect = @splat(.{ .x = 0, .y = 0, .w = 0, .h = 0 }),
    focus: ?usize = null,

    fn repaint(x: *App) void {
        _ = c.InvalidateRect(x.hwnd, null, 0);
    }

    // ------------------------------------------------------------ window and painting

    fn ensureTarget(x: *App) !void {
        if (x.rt != null) return;
        var r: c.RECT = undefined;
        _ = c.GetClientRect(x.hwnd, &r);
        const props = c.D2D1_RENDER_TARGET_PROPERTIES{ .type = c.D2D1_RENDER_TARGET_TYPE_DEFAULT, .pixelFormat = .{ .format = c.DXGI_FORMAT_UNKNOWN, .alphaMode = c.D2D1_ALPHA_MODE_UNKNOWN }, .dpiX = 96, .dpiY = 96, .usage = c.D2D1_RENDER_TARGET_USAGE_NONE, .minLevel = c.D2D1_FEATURE_LEVEL_DEFAULT };
        const own = c.D2D1_HWND_RENDER_TARGET_PROPERTIES{ .hwnd = x.hwnd, .pixelSize = .{ .width = @intCast(@max(1, r.right)), .height = @intCast(@max(1, r.bottom)) }, .presentOptions = c.D2D1_PRESENT_OPTIONS_NONE };
        var rt: *c.ID2D1HwndRenderTarget = undefined;
        try w.check(x.g.d2d.lpVtbl.*.CreateHwndRenderTarget.?(x.g.d2d, &props, &own, @ptrCast(&rt)));
        x.rt = rt;
        const base: *c.ID2D1RenderTarget = @ptrCast(rt);
        const black = gfx.d2color(0xFF000000);
        var b: *c.ID2D1SolidColorBrush = undefined;
        try w.check(base.lpVtbl.*.CreateSolidColorBrush.?(base, &black, null, @ptrCast(&b)));
        x.brush = b;
        x.scale = @as(f32, @floatFromInt(c.GetDpiForWindow(x.hwnd))) / 96;
    }

    fn dropTarget(x: *App) void {
        for (x.pictures.items) |p| freePicture(p);
        x.pictures.clearRetainingCapacity();
        if (x.brush) |b| gfx.release(b);
        if (x.rt) |r| gfx.release(r);
        x.brush = null;
        x.rt = null;
    }

    fn freePicture(p: Picture) void {
        gfx.release(p.bitmap);
        gfx.release(p.rt);
    }

    fn canvas(x: *App) Canvas {
        return .{ .g = &x.g, .rt = @ptrCast(x.rt.?), .brush = x.brush.?, .a = x.frame.allocator() };
    }

    fn paint(x: *App) !void {
        try x.ensureTarget();
        _ = x.frame.reset(.retain_capacity);
        x.zones.clearRetainingCapacity();
        x.again = false;
        x.clock += 1;
        x.t = if (x.set.dark) night else day;
        var r: c.RECT = undefined;
        _ = c.GetClientRect(x.hwnd, &r);
        x.vw = @as(f32, @floatFromInt(r.right)) / x.scale;
        x.vh = @as(f32, @floatFromInt(r.bottom)) / x.scale;
        const rt: *c.ID2D1RenderTarget = @ptrCast(x.rt.?);
        rt.lpVtbl.*.SetDpi.?(rt, 96 * x.scale, 96 * x.scale);
        rt.lpVtbl.*.SetTextAntialiasMode.?(rt, c.D2D1_TEXT_ANTIALIAS_MODE_GRAYSCALE);
        x.refresh();

        // Pictures of pages are painted first, because a target cannot be left while it is in use
        rt.lpVtbl.*.BeginDraw.?(rt);
        const v = x.canvas();
        v.transform(1, 0, 0);
        v.clear(x.t.bg);
        if (x.doc != null) try x.paintEditor(v) else try x.paintLibrary(v);
        if (x.popover != .none) x.paintPopover(v);
        if (x.dialog != .none) try x.paintDialog(v);
        const hr = rt.lpVtbl.*.EndDraw.?(rt, null, null);
        if (hr == @as(c.HRESULT, @bitCast(@as(u32, 0x8899000C)))) {
            x.dropTarget();
            x.repaint();
        }
        x.forgetPictures();
        if (x.again) x.repaint();
    }

    /// The oldest pictures go when all of them together take up too much.
    fn forgetPictures(x: *App) void {
        while (true) {
            var bytes: usize = 0;
            var oldest: usize = 0;
            for (x.pictures.items, 0..) |p, i| {
                bytes += p.bytes;
                if (p.used < x.pictures.items[oldest].used) oldest = i;
            }
            if (bytes < 256 << 20 or x.pictures.items[oldest].used == x.clock) return;
            freePicture(x.pictures.swapRemove(oldest));
        }
    }

    /// Shows how far down one is.
    fn scrollThumb(x: *App, v: Canvas, right: f32, top: f32, height: f32, all: f32, at: f32) void {
        if (all <= height + 1) return;
        const h = @max(36, height * height / all);
        v.fillRound(.{ .x = right - 9, .y = top + 3 + (height - h - 6) * std.math.clamp(at / (all - height), 0, 1), .w = 5, .h = h }, 2.5, gfx.faded(x.t.text, 0.28));
    }

    fn hot(x: *App, r: Rect) bool {
        return r.has(x.mx, x.my) and x.drag == .none;
    }
    fn zone(x: *App, r: Rect, action: Action) void {
        x.zones.append(gpa, .{ .r = r, .action = action }) catch {};
    }

    const Look = enum { card, accent, quiet, danger, on };

    fn button(x: *App, v: Canvas, r: Rect, icon: ?[]const u8, label: []const u8, look: Look, action: Action) void {
        const t = x.t;
        const over = x.hot(r) and action != .none;
        const bg: Color = switch (look) {
            .card => if (over) t.accent_soft else t.card,
            .accent => if (over) gfx.faded(t.accent, 0.88) else t.accent,
            .on => t.accent_soft,
            .danger => if (over) gfx.faded(t.danger, 0.88) else t.danger,
            .quiet => if (over) gfx.faded(t.text, 0.08) else 0,
        };
        const fg: Color = switch (look) {
            .accent, .danger => t.on_accent,
            .quiet => t.soft,
            else => t.text,
        };
        const color = if (action == .none) gfx.faded(fg, 0.35) else fg;
        if (look == .card or look == .accent or look == .danger) v.fillRound(.{ .x = r.x + 2, .y = r.y + 2, .w = r.w, .h = r.h }, 11, t.shadow);
        if (bg != 0) v.fillRound(r, 11, bg);
        if (look != .quiet) v.frame(r.inset(0.75), 10.5, if (look == .on) t.accent else t.border, 1.5);
        const style = Canvas.Style{ .size = 13.5, .weight = 600 };
        const lw = if (label.len > 0) v.textWidth(label, style) else 0;
        const iw: f32 = if (icon != null) 18 else 0;
        const gap: f32 = if (icon != null and label.len > 0) 7 else 0;
        var px = r.x + @max(8, (r.w - lw - iw - gap) / 2);
        if (icon) |i| {
            v.icon(i, px, r.y + (r.h - 18) / 2, 18, color);
            px += iw + gap;
        }
        if (label.len > 0) _ = v.text(.{ .x = px, .y = r.y, .w = r.x + r.w - px - 4, .h = r.h }, label, color, style);
        if (action != .none) x.zone(r, action);
    }

    fn field(x: *App, v: Canvas, i: usize, r: Rect, placeholder: []const u8, icon: ?[]const u8, secret: bool) !void {
        const t = x.t;
        const focused = x.focus == i;
        v.fillRound(r, 11, t.card);
        v.frame(r.inset(0.75), 10.5, if (focused) t.accent else t.border, if (focused) 2 else 1.5);
        x.zone(r, .{ .field = i });
        const e = &x.fields[i];
        var box = r.inset(4);
        box.x += 9;
        box.w -= 14;
        if (icon) |ic| {
            v.icon(ic, box.x, r.y + (r.h - 17) / 2, 17, t.muted);
            box.x += 25;
            box.w -= 25;
        }
        x.field_boxes[i] = box;
        if (e.buf.items.len == 0) _ = v.text(box, placeholder, t.muted, .{ .size = 14 });
        const shown = try v.a.dupe(u16, e.buf.items);
        if (secret) @memset(shown, 0x2022);
        const l = try x.g.uiText(shown, .body, 400, 14, 1e5, false);
        defer l.free();
        const at = l.at(e.caret);
        const shift = @min(0, box.w - 6 - at.x);
        const y = box.y + (box.h - l.size().h) / 2;
        v.clip(box);
        defer v.unclip();
        if (focused and e.caret != e.anchor) for (try l.marked(v.a, e.from(), e.to(), box.x + shift, y)) |m| v.fill(.{ .x = m.left, .y = m.top, .w = m.width, .h = m.height }, gfx.faded(t.accent, 0.3));
        v.layout(l, box.x + shift, y, t.text, null);
        if (focused and x.caret_on) v.fill(.{ .x = box.x + shift + at.x, .y = y, .w = 1.5, .h = l.size().h }, t.text);
    }

    fn drawCat(v: Canvas, r: Rect, ink: Color, eyes: Color) void {
        const s = r.w / 60;
        v.transform(s, r.x - 24 * s, r.y - 26 * s);
        defer v.transform(1, 0, 0);
        const g = v.g;
        v.shape(g.path(cat.head) catch return, ink, null, null);
        v.shape(g.path(cat.tail) catch return, ink, null, null);
        v.shape(g.path(cat.blush) catch return, 0xFFE8B4A6, null, null);
        for ([_]f32{ 40.3, 67.7 }) |px| v.oval(px, 60, 3.2, 1.9, 0xFFE8B4A6, null);
        for ([_]f32{ 45, 63 }, [_]f32{ 45.8, 62.2 }) |px, qx| {
            v.oval(px, 51, 4.6, 5.4, eyes, null);
            v.oval(qx, 52, 2.8, 2.8, ink, null);
            v.oval(qx + 1, 50.6, 1, 1, eyes, null);
        }
        v.shape(g.path(cat.mouth) catch return, 0xFFF3E4C3, null, 1.3);
    }

    // ------------------------------------------------------------ pictures of pages

    /// Paints a page once for this size, and shows that picture until the page changes.
    fn picture(x: *App, v: Canvas, name: []const u8, stamp: u64, r: Rect, l: anytype, hide: ?[]const u8) !void {
        const pw: u32 = @intFromFloat(@round(r.w * x.scale));
        const ph: u32 = @intFromFloat(@round(r.h * x.scale));
        var h = std.hash.Wyhash.init(pw);
        h.update(name);
        const id = h.final();
        const mark = stamp ^ if (hide) |hidden| std.hash.Wyhash.hash(3, hidden) else 0;
        for (x.pictures.items, 0..) |*p, i| if (p.key == id) {
            if (p.stamp == mark) {
                p.used = x.clock;
                return v.bitmap(p.bitmap, r);
            }
            freePicture(p.*);
            _ = x.pictures.swapRemove(i);
            break;
        };
        const base: *c.ID2D1RenderTarget = @ptrCast(x.rt.?);
        const size = c.D2D1_SIZE_F{ .width = @floatFromInt(pw), .height = @floatFromInt(ph) };
        const pixels = c.D2D1_SIZE_U{ .width = pw, .height = ph };
        var rt: *c.ID2D1BitmapRenderTarget = undefined;
        try w.check(base.lpVtbl.*.CreateCompatibleRenderTarget.?(base, &size, &pixels, null, c.D2D1_COMPATIBLE_RENDER_TARGET_OPTIONS_NONE, @ptrCast(&rt)));
        errdefer gfx.release(rt);
        const own: *c.ID2D1RenderTarget = @ptrCast(rt);
        var arena = std.heap.ArenaAllocator.init(gpa);
        defer arena.deinit();
        const pc = Canvas{ .g = &x.g, .rt = own, .brush = x.brush.?, .a = arena.allocator() };
        own.lpVtbl.*.SetTextAntialiasMode.?(own, c.D2D1_TEXT_ANTIALIAS_MODE_GRAYSCALE);
        own.lpVtbl.*.BeginDraw.?(own);
        const s = @as(f32, @floatFromInt(pw)) / l.view.w;
        pc.transform(s, -l.view.x * s, -l.view.y * s);
        render.page(pc, l.view, l.size, l.page.paperTemplate, l.page.paperColor, l.content, hide);
        try w.check(own.lpVtbl.*.EndDraw.?(own, null, null));
        var b: *c.ID2D1Bitmap = undefined;
        try w.check(rt.lpVtbl.*.GetBitmap.?(rt, @ptrCast(&b)));
        errdefer gfx.release(b);
        try x.pictures.append(gpa, .{ .key = id, .stamp = mark, .rt = rt, .bitmap = b, .used = x.clock, .bytes = @as(usize, pw) * ph * 4 });
        v.bitmap(b, r);
    }

    fn makeLeaf(x: *App, page: model.Page, note: model.NoteMeta) !Leaf {
        const arena = try gpa.create(std.heap.ArenaAllocator);
        arena.* = .init(gpa);
        errdefer {
            arena.deinit();
            gpa.destroy(arena);
        }
        const a = arena.allocator();
        const own = try model.dupe(a, page);
        const content = try model.parseContent(a, own.content);
        const size = model.pageSize(own.aspectRatio orelse content.aspectRatio orelse note.aspectRatio);
        const view = render.viewport(&x.g, a, content, size);
        return .{ .arena = arena, .page = own, .content = content, .size = size, .home = view, .view = view };
    }
    fn freeLeaf(l: Leaf) void {
        l.arena.deinit();
        gpa.destroy(l.arena);
    }

    // ------------------------------------------------------------ library

    fn refresh(x: *App) void {
        const revision = x.store.revision.load(.monotonic);
        if (revision == x.lib_revision) return;
        x.lib_revision = revision;
        _ = x.lib.reset(.retain_capacity);
        const a = x.lib.allocator();
        x.notes = x.store.copyNotes(a) catch &.{};
        x.books = x.store.copyNotebooks(a) catch &.{};
        x.profiles = model.profiles(a, x.books) catch &.{};
        std.mem.sort(model.NoteMeta, x.notes, {}, struct {
            fn newer(_: void, p: model.NoteMeta, q: model.NoteMeta) bool {
                return p.updatedAt > q.updatedAt;
            }
        }.newer);
        std.mem.sort(model.NotebookMeta, x.books, {}, struct {
            fn newer(_: void, p: model.NotebookMeta, q: model.NotebookMeta) bool {
                return p.updatedAt > q.updatedAt;
            }
        }.newer);
    }

    fn profile(x: *App) model.Profile {
        for (x.profiles) |p| if (eql(u8, p.id, x.set.profile)) return p;
        return if (x.profiles.len > 0) x.profiles[0] else .{ .id = "main", .name = "Me" };
    }

    fn matches(x: *App, a: Allocator, title: []const u8, preview: []const u8) bool {
        const q = std.mem.trim(u8, x.fields[0].text(a) catch return true, " ");
        return q.len == 0 or contains(a, title, q) or contains(a, preview, q);
    }

    const Section = struct { title: []const u8, tag: []const u8, notes: []const model.NoteMeta };

    fn paintLibrary(x: *App, v: Canvas) !void {
        const t = x.t;
        const a = v.a;
        const me = x.profile().id;
        const top: f32 = 124;
        const margin: f32 = 28;
        var y = top + 14 - x.lib_scroll;
        const start = y;

        var books = std.ArrayList(model.NotebookMeta).init(a);
        for (x.books) |b| if (!b.archived and eql(u8, model.ownerOf(x.profiles, b.id), me) and x.matches(a, b.title, "")) try books.append(b);
        var single = std.ArrayList(model.NoteMeta).init(a);
        var drawings = std.ArrayList(model.NoteMeta).init(a);
        var more = std.ArrayList(model.NoteMeta).init(a);
        for (x.notes) |n| {
            if (n.archived or !eql(u8, model.ownerOf(x.profiles, n.notebookId orelse n.id), me) or !x.matches(a, n.title, n.previewText)) continue;
            if (n.notebookId) |b| {
                // A notebook opens its latest note. Others in it, from old versions, are listed below it.
                const first = x.latestIn(b);
                if (first == null or !eql(u8, first.?.id, n.id)) try more.append(n);
            } else if (n.singlePageNote) try single.append(n) else try drawings.append(n);
        }

        v.clip(.{ .x = 0, .y = top, .w = x.vw, .h = x.vh - top });
        const zones_from = x.zones.items.len;
        const searching = x.fields[0].buf.items.len > 0;
        if (searching and books.items.len + single.items.len + drawings.items.len + more.items.len == 0) y = x.emptyCard(v, y, margin, "Nothing found", "Only titles and the beginnings of notes are searched", .none);
        if ((x.tab == 0 or x.tab == 1) and !(searching and books.items.len == 0)) {
            y = x.sectionHead(v, y, margin, "Notebooks", "BOOK", books.items.len, .book);
            if (books.items.len == 0) y = x.emptyCard(v, y, margin, "No notebooks here yet", "Make one, or sign in to see those from your tablet", .{ .create = .book });
            const cw: f32 = 150;
            const ch: f32 = 206;
            const per: usize = @intFromFloat(@max(1, @floor((x.vw - 2 * margin + 22) / (cw + 22))));
            for (books.items, 0..) |b, i| {
                const r = Rect{ .x = margin + @as(f32, @floatFromInt(i % per)) * (cw + 22), .y = y + @as(f32, @floatFromInt(i / per)) * (ch + 24), .w = cw, .h = ch };
                if (r.y < x.vh and r.y + r.h > top) x.paintBook(v, r, b);
            }
            if (books.items.len > 0) y += @as(f32, @floatFromInt((books.items.len + per - 1) / per)) * (ch + 24) + 6;
        }
        for ([_]Section{
            .{ .title = "More notes in notebooks", .tag = "BOOK", .notes = more.items },
            .{ .title = "Single-page notes", .tag = "NOTE", .notes = single.items },
            .{ .title = "Drawing Canvas", .tag = "CANVAS", .notes = drawings.items },
        }, 0..) |s, i| {
            if (x.tab != 0 and x.tab != @max(1, i + 1)) continue;
            if ((i == 0 or searching) and s.notes.len == 0) continue;
            const kind: ?NewKind = switch (i) {
                1 => .note,
                2 => .canvas,
                else => null,
            };
            y = x.sectionHead(v, y, margin, s.title, s.tag, s.notes.len, kind);
            if (s.notes.len == 0) {
                y = if (i == 1) x.emptyCard(v, y, margin, "No single-page notes yet", "Click here and start typing", .quick) else x.emptyCard(v, y, margin, "No drawings yet", "Sketches from your tablet appear here", .none);
                continue;
            }
            const per: usize = @intFromFloat(@max(1, @floor((x.vw - 2 * margin + 18) / (230 + 18))));
            const cw = (x.vw - 2 * margin - 18 * @as(f32, @floatFromInt(per - 1))) / @as(f32, @floatFromInt(per));
            const ch: f32 = 238;
            for (s.notes, 0..) |n, j| {
                const r = Rect{ .x = margin + @as(f32, @floatFromInt(j % per)) * (cw + 18), .y = y + @as(f32, @floatFromInt(j / per)) * (ch + 18), .w = cw, .h = ch };
                if (r.y < x.vh and r.y + r.h > top) try x.paintNote(v, r, n);
            }
            y += @as(f32, @floatFromInt((s.notes.len + per - 1) / per)) * (ch + 18) + 8;
        }
        v.unclip();
        x.lib_height = y - start + 40;
        x.lib_scroll = std.math.clamp(x.lib_scroll, 0, @max(0, x.lib_height - (x.vh - top)));
        x.scrollThumb(v, x.vw, top, x.vh - top, x.lib_height, x.lib_scroll);
        // What has been scrolled behind the bar cannot be clicked
        for (x.zones.items[zones_from..]) |*z| if (z.r.y < top) {
            z.r.h = @max(0, z.r.y + z.r.h - top);
            z.r.y = top;
        };

        // The bar
        v.fill(.{ .x = 0, .y = 0, .w = x.vw, .h = 68 }, t.bar);
        v.fill(.{ .x = 0, .y = 67, .w = x.vw, .h = 1.5 }, t.border);
        const logo = Rect{ .x = margin, .y = 15, .w = 38, .h = 38 };
        v.fillRound(logo, 10, 0xFFF3E4C3);
        v.frame(logo, 10, t.border, 1.5);
        drawCat(v, logo.inset(4), 0xFF2B2420, 0xFFFDF9EF);
        var left = logo.x + 50;
        if (x.vw > 980) left += v.text(.{ .x = left, .y = 12, .w = 200, .h = 42 }, "linen anime", t.text, .{ .face = .title, .size = 23, .weight = 700 }) + 18;
        const who = Rect{ .x = left, .y = 16, .w = @min(170, v.textWidth(x.profile().name, .{ .size = 13.5, .weight = 600 }) + 44), .h = 36 };
        if (x.profiles.len > 1) x.button(v, who, icons.down, x.profile().name, .card, .profiles);

        var right = x.vw - margin;
        const items = [_]struct { ?[]const u8, []const u8, f32, Look, Action }{
            .{ icons.bolt, "Quick Note", 122, .accent, .quick },
            .{ icons.pen, "New Note", 112, .card, .{ .create = .note } },
            .{ if (x.set.dark) icons.sun else icons.moon, "", 38, .card, .theme },
        };
        for (items) |i| {
            right -= i[2];
            x.button(v, .{ .x = right, .y = 16, .w = i[2], .h = 36 }, i[0], i[1], i[3], i[4]);
            right -= 10;
        }
        right -= x.paintCloud(v, right, 16) + 10;
        const room = right - (who.x + if (x.profiles.len > 1) who.w + 14 else 0);
        if (room > 90) {
            const sw = @min(230, room);
            try x.field(v, 0, .{ .x = right - sw, .y = 16, .w = sw, .h = 36 }, "Search", icons.search, false);
        }

        const names = [_][]const u8{ "All", "Notebooks", "Single-page notes", "Drawing Canvas" };
        const tw = (x.vw - 2 * margin - 24) / 4;
        for (names, 0..) |n, i| {
            const r = Rect{ .x = margin + @as(f32, @floatFromInt(i)) * (tw + 8), .y = 78, .w = tw, .h = 38 };
            const on = x.tab == i;
            v.fillRound(r, 11, if (on) t.accent_soft else if (x.hot(r)) t.bar else t.card);
            v.frame(r.inset(0.75), 10.5, if (on) t.accent else t.line, 1.5);
            _ = v.text(r, n, if (on) t.text else t.soft, .{ .size = 13.5, .weight = 600, .at = .center });
            x.zone(r, .{ .tab = @intCast(i) });
        }
    }

    /// How the sync is doing. Returns how wide it is.
    fn paintCloud(x: *App, v: Canvas, right: f32, y: f32) f32 {
        x.work.lock.lock();
        const state = x.work.state;
        const said = v.a.dupe(u8, x.work.message) catch "";
        x.work.lock.unlock();
        const label: []const u8 = switch (state) {
            .signed_out => "Sign in",
            .idle => "Synced",
            .busy => "Syncing",
            .offline => "Offline",
            .failed => "Not synced",
        };
        const wd: f32 = 38 + v.textWidth(label, .{ .size = 13.5, .weight = 600 }) + 14;
        const r = Rect{ .x = right - wd, .y = y, .w = wd, .h = 36 };
        x.button(v, r, if (state == .signed_out) icons.person else icons.sync, label, if (state == .signed_out) .accent else .quiet, .account);
        if (state != .signed_out) v.oval(r.x + 6, r.y + 18, 3.5, 3.5, switch (state) {
            .idle => x.t.good,
            .busy => x.t.accent,
            else => x.t.danger,
        }, null);
        _ = said;
        return wd;
    }

    fn sectionHead(x: *App, v: Canvas, y: f32, margin: f32, title: []const u8, tag: []const u8, count: usize, add: ?NewKind) f32 {
        const t = x.t;
        var px = margin + v.text(.{ .x = margin, .y = y, .w = 400, .h = 44 }, title, t.text, .{ .face = .title, .size = 20, .weight = 700 }) + 12;
        const tw = v.textWidth(tag, .{ .face = .label, .size = 10.5, .weight = 700 }) + 14;
        const r = Rect{ .x = px, .y = y + 13, .w = tw, .h = 19 };
        v.fillRound(r, 5, t.card);
        v.frame(r, 5, t.border, 1.3);
        _ = v.text(r, tag, t.text, .{ .face = .label, .size = 10.5, .weight = 700, .at = .center });
        px += tw + 9;
        _ = v.text(.{ .x = px, .y = y, .w = 60, .h = 45 }, std.fmt.allocPrint(v.a, "{d}", .{count}) catch "", t.muted, .{ .face = .label, .size = 13, .weight = 500 });
        if (add) |k| x.button(v, .{ .x = x.vw - margin - 140, .y = y + 5, .w = 140, .h = 34 }, icons.plus, switch (k) {
            .book => "New Notebook",
            .note => "New Note",
            .canvas => "New Canvas",
        }, .quiet, .{ .create = k });
        return y + 52;
    }

    fn emptyCard(x: *App, v: Canvas, y: f32, margin: f32, title: []const u8, hint: []const u8, action: Action) f32 {
        const r = Rect{ .x = margin, .y = y, .w = x.vw - 2 * margin, .h = 128 };
        x.card(v, r, x.hot(r) and action != .none);
        drawCat(v, .{ .x = r.x + r.w / 2 - 20, .y = r.y + 12, .w = 40, .h = 40 }, if (x.set.dark) 0xFFF3EAD7 else 0xFF2B2420, if (x.set.dark) 0xFF1C1713 else 0xFFFDF9EF);
        _ = v.text(.{ .x = r.x, .y = r.y + 58, .w = r.w, .h = 26 }, title, x.t.text, .{ .face = .title, .size = 16, .weight = 700, .at = .center });
        _ = v.text(.{ .x = r.x, .y = r.y + 86, .w = r.w, .h = 22 }, hint, x.t.soft, .{ .size = 13, .at = .center });
        if (action != .none) x.zone(r, action);
        return y + 150;
    }

    fn card(x: *App, v: Canvas, r: Rect, over: bool) void {
        v.fillRound(.{ .x = r.x + 3, .y = r.y + 3, .w = r.w, .h = r.h }, 13, x.t.shadow);
        v.fillRound(r, 13, x.t.card);
        v.frame(r.inset(0.75), 12.5, if (over) x.t.accent else x.t.border, if (over) 2.2 else 1.5);
    }

    fn latestIn(x: *App, book: []const u8) ?model.NoteMeta {
        for (x.notes) |n| if (!n.archived) if (n.notebookId) |b| if (eql(u8, b, book)) return n;
        return null;
    }

    fn paintBook(x: *App, v: Canvas, r: Rect, b: model.NotebookMeta) void {
        const color = parseHex(b.colorHex);
        const light = luma(color) > 150;
        const fg: Color = if (light) 0xFF2B2420 else 0xFFFFFFFF;
        const over = x.hot(r);
        v.fillRound(.{ .x = r.x + 6, .y = r.y + 5, .w = r.w, .h = r.h }, 13, 0xFF2B2420);
        v.fillRound(r, 13, color);
        if (eql(u8, b.coverStyle, "spine") or eql(u8, b.coverStyle, "classic")) v.fill(.{ .x = r.x + 13, .y = r.y + 1, .w = 2, .h = r.h - 2 }, gfx.faded(fg, 0.28));
        if (eql(u8, b.coverStyle, "grid")) {
            var i: f32 = 24;
            while (i < r.h) : (i += 24) v.line(r.x + 1, r.y + i, r.x + r.w - 1, r.y + i, gfx.faded(fg, 0.1), 1);
            i = 24;
            while (i < r.w) : (i += 24) v.line(r.x + i, r.y + 1, r.x + i, r.y + r.h - 1, gfx.faded(fg, 0.1), 1);
        }
        v.frame(r.inset(0.75), 12.5, if (over) x.t.accent else x.t.border, if (over) 2.5 else 1.5);
        v.fillRound(.{ .x = r.x + 24, .y = r.y + 18, .w = 34, .h = 34 }, 9, gfx.faded(fg, 0.16));
        v.icon(icons.cover(b.coverIcon), r.x + 31, r.y + 25, 20, fg);
        _ = v.text(.{ .x = r.x + 24, .y = r.y + 112, .w = r.w - 34, .h = 60 }, b.title, fg, .{ .size = 15, .weight = 700, .wrap = true });
        var pages: i64 = 0;
        for (x.notes) |n| if (!n.archived) if (n.notebookId) |id| if (eql(u8, id, b.id)) {
            pages += n.pageCount;
        };
        _ = v.text(.{ .x = r.x + 24, .y = r.y + r.h - 30, .w = r.w - 34, .h = 18 }, std.fmt.allocPrint(v.a, "{d} page{s}", .{ pages, if (pages == 1) "" else "s" }) catch "", gfx.faded(fg, 0.8), .{ .face = .label, .size = 11, .weight = 500 });
        x.zone(r, .{ .open_book = b.id });
        if (over) {
            x.button(v, .{ .x = r.x + r.w - 72, .y = r.y + 8, .w = 30, .h = 30 }, icons.pen, "", .card, .{ .rename_book = b.id });
            x.button(v, .{ .x = r.x + r.w - 38, .y = r.y + 8, .w = 30, .h = 30 }, icons.trash, "", .card, .{ .delete_book = b.id });
        }
    }

    fn paintNote(x: *App, v: Canvas, r: Rect, n: model.NoteMeta) !void {
        const over = x.hot(r);
        x.card(v, r, over);
        const pic = Rect{ .x = r.x + 9, .y = r.y + 9, .w = r.w - 18, .h = 142 };
        x.thumbnail(v, pic, n) catch v.fill(pic, render.paper(n.paperColor).bg);
        v.frame(pic, 2, x.t.line, 1);
        _ = v.text(.{ .x = r.x + 13, .y = r.y + 158, .w = r.w - 26, .h = 24 }, if (n.title.len > 0) n.title else "Untitled Note", x.t.text, .{ .size = 14.5, .weight = 700 });
        const preview = std.mem.replaceOwned(u8, v.a, n.previewText, "\n", " ") catch "";
        _ = v.text(.{ .x = r.x + 13, .y = r.y + 181, .w = r.w - 26, .h = 20 }, preview, x.t.soft, .{ .size = 12.5 });
        _ = v.text(.{ .x = r.x + 13, .y = r.y + 207, .w = r.w - 26, .h = 18 }, try dateText(v.a, n.updatedAt), x.t.muted, .{ .face = .label, .size = 11, .weight = 500 });
        x.zone(r, .{ .open_note = n.id });
        if (over) x.button(v, .{ .x = r.x + r.w - 42, .y = r.y + 12, .w = 30, .h = 30 }, icons.trash, "", .card, .{ .delete_note = n.id });
    }

    var thumbs_this_frame: u64 = 0;
    /// The top of the first page. One new picture per turn, so that a long list opens at once and fills up.
    fn thumbnail(x: *App, v: Canvas, r: Rect, n: model.NoteMeta) !void {
        const name = try std.fmt.allocPrint(v.a, "thumb {s}", .{n.id});
        const stamp: u64 = @bitCast(n.updatedAt);
        const pw: u32 = @intFromFloat(@round(r.w * x.scale));
        var h = std.hash.Wyhash.init(pw);
        h.update(name);
        const id = h.final();
        for (x.pictures.items) |*p| if (p.key == id and p.stamp == stamp) {
            p.used = x.clock;
            return v.bitmap(p.bitmap, r);
        };
        if (thumbs_this_frame == x.clock) {
            x.again = true;
            return v.fill(r, render.paper(n.paperColor).bg);
        }
        thumbs_this_frame = x.clock;
        var arena = std.heap.ArenaAllocator.init(gpa);
        defer arena.deinit();
        const pages = try x.store.loadPages(arena.allocator(), n.id);
        const first = if (pages.len > 0) pages[0] else model.Page{ .id = "", .paperColor = n.paperColor, .paperTemplate = n.paperTemplate };
        var l = try x.makeLeaf(first, n);
        defer freeLeaf(l);
        l.view.h = l.view.w * r.h / r.w;
        try x.picture(v, name, stamp, r, l, null);
    }

    // ------------------------------------------------------------ editor: opening and storing

    fn openNote(x: *App, id: []const u8) !void {
        const d = try gpa.create(Doc);
        d.* = .{ .arena = .init(gpa), .note = undefined };
        const a = d.arena.allocator();
        d.note = try x.store.getNote(a, id) orelse return;
        x.closeNote();
        x.doc = d;
        x.focus = null;
        try x.reload();
        if (d.leaves.items.len == 0) {
            try x.store.savePage(id, .{ .id = try model.newId(a), .paperTemplate = d.note.paperTemplate, .paperColor = d.note.paperColor, .updatedAt = now() });
            try x.reload();
        }
        x.work.add(.sync);
        x.showTitle();
    }

    /// Reads the pages again after a change here or from the cloud. Pages that are the same stay as they are.
    fn reload(x: *App) !void {
        const d = x.doc orelse return;
        d.revision = x.store.revision.load(.monotonic);
        var tmp = std.heap.ArenaAllocator.init(gpa);
        defer tmp.deinit();
        if (try x.store.getNote(d.arena.allocator(), d.note.id)) |n| d.note = n;
        const pages = try x.store.loadPages(tmp.allocator(), d.note.id);
        var next = std.ArrayListUnmanaged(Leaf){};
        for (pages) |p| {
            const old: ?usize = for (d.leaves.items, 0..) |l, i| {
                if (eql(u8, l.page.id, p.id) and l.page.updatedAt == p.updatedAt and l.page.index == p.index) break i;
            } else null;
            if (old) |i| {
                try next.append(gpa, d.leaves.swapRemove(i));
            } else try next.append(gpa, x.makeLeaf(p, d.note) catch continue);
        }
        for (d.leaves.items) |l| freeLeaf(l);
        d.leaves.deinit(gpa);
        d.leaves = next;
        d.current = @min(d.current, d.leaves.items.len -| 1);
        // A text that nobody is changing at the moment shows what came from the cloud
        if (d.typing) |*ty| if (!ty.dirty) {
            const l = x.leaf(ty.page_id) orelse return x.dropTyping();
            const fresh = for (l.content.texts) |t| {
                if (eql(u8, t.id, ty.item.id)) break t;
            } else null;
            if (fresh) |t| {
                const shown = try ty.edit.text(tmp.allocator());
                const caret = ty.edit.caret;
                if (!eql(u8, shown, t.text)) {
                    try ty.edit.set(t.text);
                    ty.edit.moveTo(caret, false);
                }
                ty.item = try model.dupe(d.arena.allocator(), t);
            } else if (ty.edit.buf.items.len > 0) x.dropTyping();
        };
    }

    fn leaf(x: *App, id: []const u8) ?*Leaf {
        for (x.doc.?.leaves.items) |*l| if (eql(u8, l.page.id, id)) return l;
        return null;
    }

    fn closeNote(x: *App) void {
        const d = x.doc orelse return;
        x.endTyping();
        if (d.unsent) x.work.add(.{ .push = d.note.id });
        x.doc = null;
        for (d.leaves.items) |l| freeLeaf(l);
        d.leaves.deinit(gpa);
        d.arena.deinit();
        gpa.destroy(d);
        x.popover = .none;
        x.showTitle();
    }

    fn showTitle(x: *App) void {
        var buf: [300]u16 = undefined;
        const name = if (x.doc) |d| model.take(d.note.title, 80) else "";
        var utf: [400]u8 = undefined;
        const all = std.fmt.bufPrint(&utf, "{s}{s}Linen Anime", .{ name, if (name.len > 0) " - " else "" }) catch "Linen Anime";
        const n = std.unicode.utf8ToUtf16Le(&buf, all) catch return;
        buf[n] = 0;
        _ = c.SetWindowTextW(x.hwnd, &buf);
    }

    /// Stores a change of one page, made to what is stored now and not to what is on the screen.
    fn storePage(x: *App, id: []const u8, text_id: []const u8, raw: ?[]const u8) !void {
        const d = x.doc.?;
        x.store.lock.lock();
        defer x.store.lock.unlock();
        var arena = std.heap.ArenaAllocator.init(gpa);
        defer arena.deinit();
        const a = arena.allocator();
        var p = try x.store.loadPage(a, d.note.id, id);
        p.content = try model.withRawText(a, p.content, text_id, raw);
        p.updatedAt = @max(now(), p.updatedAt + 1);
        try x.store.savePage(d.note.id, p);
        try x.storeNote();
    }

    /// The note itself: when it was changed, how many pages it has, and its first words.
    fn storeNote(x: *App) !void {
        const d = x.doc.?;
        var arena = std.heap.ArenaAllocator.init(gpa);
        defer arena.deinit();
        const a = arena.allocator();
        var n = try x.store.getNote(a, d.note.id) orelse return;
        const pages = try x.store.loadPages(a, n.id);
        if (pages.len > 0) {
            const first = try model.parseContent(a, pages[0].content);
            var words = std.ArrayList(u8).init(a);
            for (first.texts, 0..) |t, i| {
                if (i > 0) try words.append(' ');
                try words.appendSlice(t.text);
            }
            n.previewText = if (words.items.len > 0) model.take(words.items, 180) else if (first.strokes.len > 0) try std.fmt.allocPrint(a, "{d} ink strokes", .{first.strokes.len}) else "";
        }
        n.pageCount = @intCast(@max(1, pages.len));
        n.updatedAt = @max(now(), n.updatedAt + 1);
        try x.store.putNote(n);
        d.unsent = true;
        _ = c.SetTimer(x.hwnd, timer_push, 2500, null);
        try x.reload();
    }

    fn failed(x: *App, e: anyerror) void {
        var buf: [300]u8 = undefined;
        const words = std.fmt.bufPrint(&buf, "That could not be saved ({s}). Is the drive with your notes still connected?", .{@errorName(e)}) catch return;
        var wide: [300]u16 = undefined;
        const n = std.unicode.utf8ToUtf16Le(&wide, words) catch return;
        wide[n] = 0;
        _ = c.MessageBoxW(x.hwnd, &wide, w.L("Linen Anime").ptr, c.MB_OK | c.MB_ICONWARNING);
    }

    // ------------------------------------------------------------ editor: typing

    fn dropTyping(x: *App) void {
        const d = x.doc orelse return;
        if (d.typing) |*ty| ty.edit.deinit();
        d.typing = null;
        x.store.lock.lock();
        x.store.typing_in = null;
        x.store.lock.unlock();
    }

    /// Stores what has been typed and goes on.
    fn saveTyping(x: *App) void {
        x.saveTypingOrFail() catch |e| x.failed(e);
    }

    fn saveTypingOrFail(x: *App) !void {
        const d = x.doc orelse return;
        const ty = if (d.typing) |*ty| ty else return;
        if (!ty.dirty) return;
        const a = d.arena.allocator();
        const words = try ty.edit.text(a);
        const page = blk: {
            x.store.lock.lock();
            defer x.store.lock.unlock();
            break :blk x.store.loadPage(a, d.note.id, ty.page_id) catch |e| {
                if (e != error.FileNotFound) return e;
                // The page was deleted on another device. What is being typed gets a new one.
                const id = try x.insertPage(d.leaves.items.len -| 1, false);
                ty.page_id = try a.dupe(u8, id);
                break :blk try x.store.loadPage(a, d.note.id, ty.page_id);
            };
        };
        const before = try model.rawText(a, page.content, ty.item.id);
        const blank = std.mem.trim(u8, words, " \n").len == 0;
        var after: ?[]const u8 = null;
        if (!blank) {
            if (!eql(u8, words, ty.item.text)) ty.item.eraserPaths = &.{};
            ty.item.text = words;
            after = try model.rawText(a, try model.withText(a, page.content, ty.item.id, ty.item), ty.item.id);
        }
        ty.dirty = false;
        x.store.lock.lock();
        x.store.typing_in = null;
        x.store.lock.unlock();
        if (before == null and after == null) return;
        errdefer ty.dirty = true;
        try x.storePage(ty.page_id, ty.item.id, after);
        try d.undo.append(a, .{ .page_id = ty.page_id, .text_id = ty.item.id, .before = before, .after = after });
        d.redo.clearRetainingCapacity();
    }

    fn endTyping(x: *App) void {
        x.saveTyping();
        x.dropTyping();
        _ = c.KillTimer(x.hwnd, timer_save);
        x.popover = .none;
    }

    /// Something was typed: it is stored after a short pause.
    fn typed(x: *App) void {
        const d = x.doc orelse return;
        const ty = if (d.typing) |*ty| ty else return;
        ty.dirty = true;
        x.store.lock.lock();
        x.store.typing_in = d.note.id;
        x.store.lock.unlock();
        _ = c.SetTimer(x.hwnd, timer_save, 900, null);
        x.fit() catch {};
        x.caret_on = true;
        x.showCaret();
        x.repaint();
    }

    fn fontOf(ty: *const Typing) gfx.Font {
        return gfx.pageFont(ty.item.fontId);
    }

    /// Breaks full lines, and goes on on the next page when this one is full.
    fn fit(x: *App) !void {
        const d = x.doc.?;
        for (0..200) |_| {
            const ty = &d.typing.?;
            const font = fontOf(ty);
            const size = render.textSize(ty.item);
            try ty.edit.reflow(&x.g, font, ty.item.bold, size, ty.width);
            const l = x.leaf(ty.page_id) orelse return;
            if (l.content.unlimitedCanvas or ty.edit.caret != ty.edit.buf.items.len) return;
            const room = @floor((l.size.h - 36 - ty.item.baselineY) / font.lineHeight(size)) + 1;
            var lines: f32 = 1;
            var cut: usize = 0;
            for (ty.edit.buf.items, 0..) |ch, i| if (ch == '\n' or ch == edits.soft or ch == edits.extra) {
                if (lines == room) cut = i;
                lines += 1;
            };
            if (room < 1 or lines <= room or cut == 0) return;
            const a = d.arena.allocator();
            const rest = try edits.plain(a, ty.edit.buf.items[cut + 1 ..]);
            const item = ty.item;
            const at = for (d.leaves.items, 0..) |q, i| {
                if (eql(u8, q.page.id, ty.page_id)) break i;
            } else return;
            ty.edit.buf.shrinkRetainingCapacity(cut);
            ty.edit.moveTo(cut, false);
            ty.dirty = true;
            try x.saveTypingOrFail();
            x.dropTyping();
            const next_empty = at + 1 < d.leaves.items.len and isEmpty(d.leaves.items[at + 1].content);
            const id = if (next_empty) d.leaves.items[at + 1].page.id else try x.insertPage(at, false);
            const q = x.leaf(id) orelse return;
            try x.beginNew(q, item.x, firstLine(q, font, size));
            const next = &d.typing.?;
            next.item.fontId = item.fontId;
            next.item.fontSize = item.fontSize;
            next.item.bold = item.bold;
            next.item.colorArgb = item.colorArgb;
            next.item.rainbow = item.rainbow;
            try next.edit.set(rest);
            next.dirty = true;
        }
    }

    fn isEmpty(k: model.Content) bool {
        return k.texts.len == 0 and k.strokes.len == 0 and k.shapes.len == 0 and k.images.len == 0;
    }

    /// Lines of a ruled page are where the rules are.
    fn onRule(l: *const Leaf, y: f32) f32 {
        if (!eql(u8, l.page.paperTemplate, "lined") or l.content.unlimitedCanvas) return y;
        return @max(112, @round((y + 6) / 56) * 56) - 6;
    }

    /// How large new text is. On ruled paper its lines are exactly as far apart as the rules.
    fn newSize(l: *const Leaf, font: gfx.Font) f32 {
        const usual = @round(font.usualSize());
        const ruled = eql(u8, l.page.paperTemplate, "lined") and !l.content.unlimitedCanvas;
        return if (ruled) @min(usual, 56 / font.lineHeight(1)) else usual;
    }

    fn firstLine(l: *const Leaf, font: gfx.Font, size: f32) f32 {
        return onRule(l, 60 + font.ascent * size + 28);
    }

    fn inkFor(x: *App, paper: []const u8) i64 {
        const all = inksFor(paper);
        return all[@min(x.set.ink, all.len - 1)];
    }

    /// A new text at this place on the page. Nothing is stored before something is typed.
    fn beginNew(x: *App, l: *Leaf, px: f32, baseline: f32) !void {
        const d = x.doc.?;
        const a = d.arena.allocator();
        const font = gfx.pageFont(x.set.font);
        const left = if (l.content.unlimitedCanvas) px else std.math.clamp(px, 24, l.size.w - 160);
        d.typing = .{
            .page_id = try a.dupe(u8, l.page.id),
            .item = .{ .id = try model.newId(a), .text = "", .x = left, .baselineY = baseline, .fontSize = newSize(l, font), .fontId = font.id, .bold = x.set.bold, .colorArgb = x.inkFor(l.page.paperColor) },
            .edit = try .init(gpa, ""),
            .width = if (l.content.unlimitedCanvas) 1100 else l.size.w - left - 36,
        };
        x.caret_on = true;
        x.focus = null;
    }

    fn beginOld(x: *App, l: *Leaf, t: model.Text) !void {
        const d = x.doc.?;
        const a = d.arena.allocator();
        const box = render.textBox(&x.g, a, t);
        d.typing = .{
            .page_id = try a.dupe(u8, l.page.id),
            .item = try model.dupe(a, t),
            .edit = try .init(gpa, t.text),
            .width = @max(box.w + 2, if (l.content.unlimitedCanvas) 1100 else l.size.w - t.x - 36),
        };
        d.typing.?.item.eraserPaths = try copyErasers(a, t.eraserPaths);
        const ty = &d.typing.?;
        try ty.edit.softenBreaks(&x.g, fontOf(ty), t.bold, render.textSize(t), ty.width);
        x.focus = null;
        x.caret_on = true;
    }

    fn copyErasers(a: Allocator, all: []const model.EraserPath) ![]const model.EraserPath {
        const out = try a.alloc(model.EraserPath, all.len);
        for (out, all) |*o, e| o.* = .{ .radius = e.radius, .xs = try a.dupe(f32, e.xs), .ys = try a.dupe(f32, e.ys) };
        return out;
    }

    /// Typing without having clicked anywhere goes on below what is on the page.
    fn beginBelow(x: *App) !void {
        const d = x.doc.?;
        if (d.leaves.items.len == 0) return;
        const font = gfx.pageFont(x.set.font);
        var l = &d.leaves.items[d.current];
        const size = newSize(l, font);
        const left: f32 = if (eql(u8, l.page.paperTemplate, "lined")) 148 else 96;
        const used = render.bounds(&x.g, x.frame.allocator(), l.content);
        var y = firstLine(l, font, size);
        if (used) |b| y = onRule(l, @max(y, b.y + b.h + font.ascent * size + 14));
        if (y > l.size.h - 60 and !l.content.unlimitedCanvas) {
            const id = if (d.current + 1 < d.leaves.items.len and isEmpty(d.leaves.items[d.current + 1].content)) d.leaves.items[d.current + 1].page.id else try x.insertPage(d.current, false);
            l = x.leaf(id) orelse return;
            y = firstLine(l, font, size);
        }
        try x.beginNew(l, left, y);
        x.showCaret();
    }

    fn typingLayout(x: *App, ty: *Typing) !gfx.Layout {
        return x.g.pageText(ty.edit.buf.items, fontOf(ty), ty.item.bold, render.textSize(ty.item), null);
    }

    /// Where the text that is being typed is on the screen.
    fn typingBox(x: *App, ty: *Typing, l: *const Leaf) !Rect {
        const lay = try x.typingLayout(ty);
        defer lay.free();
        const s = l.scale();
        const m = lay.size();
        const top = ty.item.baselineY - fontOf(ty).ascent * render.textSize(ty.item);
        return .{ .x = l.box.x + (ty.item.x - l.view.x) * s, .y = l.box.y + (top - l.view.y) * s, .w = @max(40, m.w) * s, .h = m.h * s };
    }

    /// Scrolls so that the caret can be seen.
    fn showCaret(x: *App) void {
        const d = x.doc orelse return;
        const ty = if (d.typing) |*ty| ty else return;
        x.arrange();
        const l = x.leaf(ty.page_id) orelse return;
        const lay = x.typingLayout(ty) catch return;
        defer lay.free();
        const s = l.scale();
        const at = lay.at(ty.edit.caret);
        const y = l.box.y + (ty.item.baselineY - fontOf(ty).ascent * render.textSize(ty.item) + at.y - l.view.y) * s;
        if (x.fullLeaf() != null) {
            const cx = l.box.x + (ty.item.x + at.x - l.view.x) * s;
            const dx = if (cx < 40) cx - 120 else if (cx > x.vw - 40) cx - x.vw + 160 else 0;
            const dy = if (y < bar_h + 20) y - bar_h - 60 else if (y + at.h * s > x.vh - 30) y + at.h * s - x.vh + 90 else 0;
            return x.pan(dx, dy);
        }
        if (y < bar_h + 20) d.scroll += y - bar_h - 60;
        if (y + at.h * s > x.vh - 30) d.scroll += y + at.h * s - x.vh + 90;
        d.scroll = @max(0, d.scroll);
        const px = l.box.x + (ty.item.x + at.x - l.view.x) * s;
        if (px < x.sideWidth() + 20) d.side_shift += px - x.sideWidth() - 80;
        if (px > x.vw - 20) d.side_shift += px - x.vw + 120;
        for (d.leaves.items, 0..) |q, i| if (eql(u8, q.page.id, ty.page_id)) {
            d.current = i;
        };
    }

    fn undoStep(x: *App, back: bool) !void {
        const d = x.doc orelse return;
        x.endTyping();
        const from = if (back) &d.undo else &d.redo;
        const to = if (back) &d.redo else &d.undo;
        const u = from.pop() orelse return;
        if (x.leaf(u.page_id) == null) return;
        if (d.full) |id| if (!eql(u8, id, u.page_id)) {
            d.full = null;
        };
        try x.storePage(u.page_id, u.text_id, if (back) u.before else u.after);
        try to.append(d.arena.allocator(), u);
        const l = x.leaf(u.page_id) orelse return;
        for (l.content.texts) |t| if (eql(u8, t.id, u.text_id)) {
            try x.beginOld(l, t);
            x.showCaret();
        };
    }

    /// Changes the look of the text that is being typed, and of the texts after it.
    fn restyle(x: *App) void {
        const d = x.doc orelse return;
        if (d.typing != null) x.typed();
    }

    // ------------------------------------------------------------ editor: pages

    /// A new page after the last one of the same chapter. Returns its id.
    fn insertPage(x: *App, after: usize, unlimited: bool) ![]const u8 {
        const d = x.doc.?;
        const a = d.arena.allocator();
        var tmp = std.heap.ArenaAllocator.init(gpa);
        defer tmp.deinit();
        x.store.lock.lock();
        defer x.store.lock.unlock();
        const pages = try x.store.loadPages(tmp.allocator(), d.note.id);
        const like: ?model.Page = if (pages.len > 0) pages[@min(after, pages.len - 1)] else null;
        const content = if (like) |p| try model.parseContent(tmp.allocator(), p.content) else model.Content{};
        const at = if (like == null) 0 else @min(after, pages.len - 1) + 1;
        const ratio = if (like) |p| p.aspectRatio orelse content.aspectRatio orelse d.note.aspectRatio else d.note.aspectRatio;
        const id = try model.newId(a);
        try x.store.savePage(d.note.id, .{
            .id = id,
            .index = @intCast(at),
            .paperTemplate = if (like) |p| p.paperTemplate else d.note.paperTemplate,
            .paperColor = if (like) |p| p.paperColor else d.note.paperColor,
            .aspectRatio = ratio,
            .updatedAt = now(),
            .content = try model.emptyContent(tmp.allocator(), ratio, content.chapterId, content.chapterTitle, unlimited),
        });
        try x.renumber(pages[at..], at + 1);
        try x.storeNote();
        return id;
    }

    fn renumber(x: *App, pages: []const model.Page, from: usize) !void {
        for (pages, from..) |p, i| if (p.index != @as(i64, @intCast(i))) {
            var q = p;
            q.index = @intCast(i);
            q.updatedAt = @max(now(), p.updatedAt + 1);
            try x.store.savePage(x.doc.?.note.id, q);
        };
    }

    fn addPage(x: *App, unlimited: bool) !void {
        const d = x.doc.?;
        x.endTyping();
        // After the chapter that is open, which without chapters is the end
        var at = d.current;
        const chapter = if (d.leaves.items.len > 0) d.leaves.items[at].content.chapterId else null;
        for (d.leaves.items, 0..) |l, i| {
            const same = if (l.content.chapterId) |k| chapter != null and eql(u8, k, chapter.?) else chapter == null;
            if (same) at = i;
        }
        const id = try x.insertPage(at, unlimited);
        for (d.leaves.items, 0..) |l, i| if (eql(u8, l.page.id, id)) x.goTo(i);
        if (unlimited) try x.maximize(id);
    }

    // Among the other pages an unlimited canvas is a page that shows all of it. Maximized it has the whole window and no edges.

    const usual_scale: f32 = 860.0 / 1240.0;

    fn fullLeaf(x: *App) ?*Leaf {
        const d = x.doc orelse return null;
        const l = x.leaf(d.full orelse return null) orelse return null;
        return if (l.content.unlimitedCanvas) l else null;
    }

    fn maximize(x: *App, id: []const u8) !void {
        const d = x.doc.?;
        x.endTyping();
        for (d.leaves.items, 0..) |l, i| if (eql(u8, l.page.id, id)) {
            d.current = i;
            d.full = try d.arena.allocator().dupe(u8, id);
            x.wholeCanvas();
        };
    }

    /// An empty canvas starts like a page. Otherwise everything on it can be seen.
    fn wholeCanvas(x: *App) void {
        const d = x.doc.?;
        const l = x.fullLeaf() orelse return;
        const high = x.vh - bar_h;
        const h = l.home;
        const page = h.x == 0 and h.y == 0 and h.w == l.size.w;
        d.full_scale = if (page) usual_scale else std.math.clamp(@min(x.vw / h.w, high / h.h), 0.17, usual_scale);
        d.pan_x = h.x + h.w / 2 - x.vw / d.full_scale / 2;
        d.pan_y = if (page) -30 else h.y + h.h / 2 - high / d.full_scale / 2;
    }

    fn leaveFull(x: *App) void {
        const d = x.doc.?;
        x.endTyping();
        d.full = null;
        x.goTo(d.current);
    }

    fn pan(x: *App, dx: f32, dy: f32) void {
        const d = x.doc.?;
        d.pan_x = std.math.clamp(d.pan_x + dx / d.full_scale, -100_000, 100_000);
        d.pan_y = std.math.clamp(d.pan_y + dy / d.full_scale, -100_000, 100_000);
    }

    /// Painted in tiles that stay the same while the canvas is moved.
    fn paintFull(x: *App, v: Canvas, l: *const Leaf, hide: ?[]const u8) !void {
        const tile: f32 = 1024;
        const px = l.scale() * x.scale;
        const ox = @round(l.view.x * px);
        const oy = @round(l.view.y * px);
        var iy = @floor(oy / tile);
        while (iy * tile < oy + l.box.h * x.scale) : (iy += 1) {
            var ix = @floor(ox / tile);
            while (ix * tile < ox + l.box.w * x.scale) : (ix += 1) {
                var part = l.*;
                part.view = .{ .x = ix * tile / px, .y = iy * tile / px, .w = tile / px, .h = tile / px };
                const r = Rect{ .x = l.box.x + (ix * tile - ox) / x.scale, .y = l.box.y + (iy * tile - oy) / x.scale, .w = tile / x.scale, .h = tile / x.scale };
                try x.picture(v, try std.fmt.allocPrint(v.a, "full {s} {d} {d} {d}", .{ l.page.id, px, ix, iy }), @bitCast(l.page.updatedAt), r, part, hide);
            }
        }
    }

    fn goTo(x: *App, i: usize) void {
        const d = x.doc.?;
        x.arrange();
        if (i >= d.leaves.items.len) return;
        d.current = i;
        d.scroll = @max(0, d.scroll + d.leaves.items[i].box.y - bar_h - 38);
    }

    fn deletePage(x: *App, id: []const u8) !void {
        const d = x.doc.?;
        x.endTyping();
        if (d.leaves.items.len < 2) return;
        try x.store.deletePage(d.note.id, id);
        try x.storeNote();
    }

    // ------------------------------------------------------------ editor: painting

    const bar_h: f32 = 60;
    const side_w: f32 = 168;

    fn sideWidth(x: *App) f32 {
        return if (x.set.sidebar and x.vw > 700 and x.fullLeaf() == null) side_w else 0;
    }

    /// Gives every page its place on the screen.
    fn arrange(x: *App) void {
        const d = x.doc.?;
        for (d.leaves.items) |*l| l.view = l.home;
        if (x.fullLeaf()) |full| {
            for (d.leaves.items) |*l| l.box = .{ .x = -1e6, .y = -1e6, .w = 1, .h = 1 };
            // On whole pixels, so that ink stays sharp
            const px = d.full_scale * x.scale;
            full.box = .{ .x = 0, .y = bar_h, .w = x.vw, .h = x.vh - bar_h };
            full.view = .{ .x = @round(d.pan_x * px) / px, .y = @round(d.pan_y * px) / px, .w = x.vw / d.full_scale, .h = (x.vh - bar_h) / d.full_scale };
            return;
        }
        d.full = null;
        const left = x.sideWidth();
        const room = x.vw - left;
        var y = bar_h + 38 - d.scroll;
        const start = y;
        var widest: f32 = 0;
        for (d.leaves.items) |l| widest = @max(widest, @min(room - 56, 860 * l.size.w / 1240) * x.set.zoom);
        d.side_shift = std.math.clamp(d.side_shift, 0, @max(0, widest + 56 - room));
        for (d.leaves.items) |*l| {
            const pw = @min(room - 56, 860 * l.size.w / 1240) * x.set.zoom;
            l.box = .{ .x = left - d.side_shift + @max(28, (room - pw) / 2), .y = y, .w = pw, .h = pw * l.view.h / l.view.w };
            y += l.box.h + 44;
        }
        d.height = y - start + 38 + 70;
    }

    fn paintEditor(x: *App, v: Canvas) !void {
        const d = x.doc.?;
        const t = x.t;
        if (d.revision != x.store.revision.load(.monotonic)) x.reload() catch {};
        x.arrange();
        if (x.fullLeaf()) |l| {
            const ty: ?*Typing = if (d.typing) |*q| q else null;
            const here = ty != null and eql(u8, ty.?.page_id, l.page.id);
            v.clip(l.box);
            try x.paintFull(v, l, if (here) ty.?.item.id else null);
            if (ty == null) {
                const hint = "Click to type  ·  Drag or scroll to move  ·  Ctrl + wheel to zoom  ·  Home shows everything";
                const style = Canvas.Style{ .size = 12.5, .weight = 500 };
                const r = Rect{ .x = 14, .y = x.vh - 42, .w = @min(v.textWidth(hint, style) + 30, x.vw - 28), .h = 28 };
                v.fillRound(r, 14, gfx.faded(t.card, 0.92));
                _ = v.text(.{ .x = r.x + 14, .y = r.y, .w = r.w - 14, .h = r.h }, hint, t.muted, style);
            }
            if (here) try x.paintTyping(v, ty.?, l);
            v.unclip();
            return x.paintBar(v);
        }
        const max = @max(0, d.height - (x.vh - bar_h));
        if (d.scroll > max) {
            d.scroll = max;
            x.arrange();
        }
        v.clip(.{ .x = x.sideWidth(), .y = bar_h, .w = x.vw, .h = x.vh });
        const typing: ?*Typing = if (d.typing) |*ty| ty else null;
        for (d.leaves.items, 0..) |*l, i| {
            if (l.box.y > x.vh or l.box.y + l.box.h < bar_h) continue;
            if (typing == null and l.box.y < bar_h + (x.vh - bar_h) / 2) d.current = i;
            const label = if (l.content.chapterId != null) try std.fmt.allocPrint(v.a, "{s}  ·  Page {d}", .{ l.content.chapterTitle orelse "Untitled Chapter", i + 1 }) else try std.fmt.allocPrint(v.a, "Page {d}", .{i + 1});
            const words = if (l.content.unlimitedCanvas) try std.fmt.allocPrint(v.a, "{s}  ·  Unlimited canvas", .{label}) else label;
            if (l.content.unlimitedCanvas) x.button(v, .{ .x = @min(l.box.x + l.box.w, x.vw - 16) - 116, .y = l.box.y - 34, .w = 116, .h = 29 }, icons.expand, "Maximize", .card, .{ .maximize = l.page.id });
            _ = v.text(.{ .x = l.box.x, .y = l.box.y - 28, .w = l.box.w - if (l.content.unlimitedCanvas) @as(f32, 124) else 0, .h = 24 }, words, t.muted, .{ .face = .label, .size = 11.5, .weight = 500 });
            v.fill(.{ .x = l.box.x + 4, .y = l.box.y + 5, .w = l.box.w, .h = l.box.h }, t.shadow);
            const here = typing != null and eql(u8, typing.?.page_id, l.page.id);
            try x.picture(v, l.page.id, @bitCast(l.page.updatedAt), l.box, l.*, if (here) typing.?.item.id else null);
            v.frame(l.box, 0, render.paper(l.page.paperColor).edge, 1.2);
            if (here) try x.paintTyping(v, typing.?, l);
        }
        if (d.leaves.items.len > 0) {
            const last = d.leaves.items[d.leaves.items.len - 1].box;
            const r = Rect{ .x = last.x + last.w / 2 - 170, .y = last.y + last.h + 24, .w = 130, .h = 40 };
            x.button(v, r, icons.plus, "Add page", .card, .add_page);
            x.button(v, .{ .x = r.x + 138, .y = r.y, .w = 202, .h = 40 }, icons.expand, "Add unlimited canvas", .card, .add_canvas);
        }
        v.unclip();
        x.scrollThumb(v, x.vw, bar_h, x.vh - bar_h, d.height, d.scroll);
        if (x.sideWidth() > 0) try x.paintSide(v);
        x.paintBar(v);
    }

    fn paintTyping(x: *App, v: Canvas, ty: *Typing, l: *const Leaf) !void {
        const lay = try x.typingLayout(ty);
        defer lay.free();
        const p = render.paper(l.page.paperColor);
        const mark: Color = if (p.dark) 0xFFD6A576 else 0xFF8A5A36;
        const s = l.scale();
        const size = render.textSize(ty.item);
        const top = ty.item.baselineY - fontOf(ty).ascent * size;
        v.clip(l.box);
        v.transform(s, l.box.x - l.view.x * s, l.box.y - l.view.y * s);
        const e = &ty.edit;
        if (e.caret != e.anchor) for (try lay.marked(v.a, e.from(), e.to(), ty.item.x, top)) |m| v.fill(.{ .x = m.left, .y = m.top, .w = @max(8, m.width), .h = m.height }, gfx.faded(mark, 0.35));
        const rainbow = if (ty.item.rainbow) render.rainbowBrush(v, p.dark) else null;
        v.layout(lay, ty.item.x, top, @truncate(@as(u64, @bitCast(ty.item.colorArgb))), rainbow);
        if (rainbow) |r| gfx.release(r);
        const at = lay.at(e.caret);
        const line = (fontOf(ty).ascent + fontOf(ty).descent) * size;
        if (x.caret_on) v.fill(.{ .x = ty.item.x + at.x - 1, .y = top + at.y, .w = @max(2.4, 1.6 / s), .h = line }, mark);
        v.transform(1, 0, 0);
        v.unclip();
        const box = (try x.typingBox(ty, l)).inset(-7);
        v.dashedFrame(box, 6, gfx.faded(mark, 0.8), 1.2);
        // Beside the text when there is room, because above it is often another line
        const beside = box.x - 66 >= @max(l.box.x, x.sideWidth());
        const bx = if (beside) box.x - 66 else box.x;
        const by = @max(bar_h + 4, if (beside) box.y + (box.h - 28) / 2 * @min(1, 60 / box.h) else box.y - 33);
        x.button(v, .{ .x = bx, .y = by, .w = 28, .h = 28 }, icons.move, "", .card, .grab_text);
        x.button(v, .{ .x = bx + 33, .y = by, .w = 28, .h = 28 }, icons.trash, "", .card, .delete_text);
        // Where the window for Chinese, Japanese or Korean input belongs
        const imc = c.ImmGetContext(x.hwnd);
        if (imc != null) {
            var form = c.COMPOSITIONFORM{ .dwStyle = c.CFS_POINT, .ptCurrentPos = .{ .x = @intFromFloat((l.box.x + (ty.item.x + at.x - l.view.x) * s) * x.scale), .y = @intFromFloat((l.box.y + (top + at.y - l.view.y) * s) * x.scale) }, .rcArea = std.mem.zeroes(c.RECT) };
            _ = c.ImmSetCompositionWindow(imc, &form);
            _ = c.ImmReleaseContext(x.hwnd, imc);
        }
    }

    fn paintSide(x: *App, v: Canvas) !void {
        const d = x.doc.?;
        const t = x.t;
        const below: f32 = 88;
        const area = Rect{ .x = 0, .y = bar_h, .w = side_w, .h = x.vh - bar_h - below };
        v.fill(.{ .x = 0, .y = bar_h, .w = side_w, .h = x.vh }, t.bar);
        v.fill(.{ .x = side_w - 1, .y = bar_h, .w = 1, .h = x.vh }, t.line);
        v.clip(area);
        var y = bar_h + 14 - d.side_scroll;
        const start = y;
        var chapter: []const u8 = "";
        const from = x.zones.items.len;
        for (d.leaves.items, 0..) |*l, i| {
            const k = l.content.chapterId orelse "";
            if (!eql(u8, k, chapter)) {
                chapter = k;
                _ = v.text(.{ .x = 16, .y = y, .w = side_w - 28, .h = 24 }, if (k.len > 0) l.content.chapterTitle orelse "Untitled Chapter" else "General", t.text, .{ .size = 13, .weight = 700 });
                y += 28;
            }
            const pw: f32 = 104;
            const r = Rect{ .x = 34, .y = y, .w = pw, .h = pw * l.view.h / l.view.w };
            if (r.y < x.vh and r.y + r.h > bar_h) {
                try x.picture(v, l.page.id, @bitCast(l.page.updatedAt), r, l.*, null);
                const on = i == d.current;
                v.frame(r, 3, if (on) t.accent else t.line, if (on) 2.5 else 1);
                _ = v.text(.{ .x = 6, .y = r.y, .w = 24, .h = 18 }, try std.fmt.allocPrint(v.a, "{d}", .{i + 1}), if (on) t.accent else t.muted, .{ .face = .label, .size = 11, .weight = 700, .at = .right });
                const whole = Rect{ .x = 0, .y = r.y - 4, .w = side_w, .h = r.h + 8 };
                x.zone(whole, .{ .go_page = i });
                if (x.hot(whole) and d.leaves.items.len > 1) x.button(v, .{ .x = r.x + r.w - 30, .y = r.y + 4, .w = 26, .h = 26 }, icons.trash, "", .card, .{ .delete_page = l.page.id });
            }
            y += r.h + 16;
        }
        d.side_height = y - start + 20;
        d.side_scroll = std.math.clamp(d.side_scroll, 0, @max(0, d.side_height - area.h));
        x.scrollThumb(v, side_w, bar_h, area.h, d.side_height, d.side_scroll);
        for (x.zones.items[from..]) |*z| if (z.r.y < bar_h) {
            z.r.h = @max(0, z.r.y + z.r.h - bar_h);
            z.r.y = bar_h;
        };
        // Always in reach, however many pages there are
        v.unclip();
        y = x.vh - below;
        x.zone(.{ .x = 0, .y = y, .w = side_w, .h = below }, .none);
        v.fill(.{ .x = 0, .y = y, .w = side_w, .h = 1 }, t.line);
        x.button(v, .{ .x = 10, .y = y + 9, .w = side_w - 20, .h = 32 }, icons.plus, "Add page", .quiet, .add_page);
        x.button(v, .{ .x = 10, .y = y + 47, .w = side_w - 20, .h = 32 }, icons.expand, "Add canvas", .quiet, .add_canvas);
    }

    fn paintBar(x: *App, v: Canvas) void {
        const d = x.doc.?;
        const t = x.t;
        v.fill(.{ .x = 0, .y = 0, .w = x.vw, .h = bar_h }, t.bar);
        v.fill(.{ .x = 0, .y = bar_h - 1, .w = x.vw, .h = 1.5 }, t.border);
        // A click on the bar never reaches the page under it
        x.zone(.{ .x = 0, .y = 0, .w = x.vw, .h = bar_h }, .none);
        const y: f32 = 12;
        x.button(v, .{ .x = 10, .y = y, .w = 38, .h = 36 }, icons.back, "", .quiet, .back);
        if (x.fullLeaf() != null) x.button(v, .{ .x = 50, .y = y, .w = 38, .h = 36 }, icons.collapse, "", .on, .leave_full) else x.button(v, .{ .x = 50, .y = y, .w = 38, .h = 36 }, icons.sidebar, "", if (x.set.sidebar) .on else .quiet, .sidebar);

        const paper = if (d.leaves.items.len > 0) d.leaves.items[d.current].page.paperColor else d.note.paperColor;
        const ty: ?*Typing = if (d.typing) |*q| q else null;
        const font = gfx.pageFont(if (ty) |q| q.item.fontId else x.set.font);
        const bold = if (ty) |q| q.item.bold else x.set.bold;
        const tools_w: f32 = 150 + 8 + 38 + 8 + (if (ty != null) @as(f32, 112) else 0) + 3 * 32 + 40;
        const cloud_w = x.paintCloud(v, x.vw - 14, y);
        var right = x.vw - 14 - cloud_w - 8;
        x.button(v, .{ .x = right - 38, .y = y, .w = 38, .h = 36 }, icons.redo, "", .quiet, if (d.redo.items.len > 0) .redo else .none);
        x.button(v, .{ .x = right - 78, .y = y, .w = 38, .h = 36 }, icons.undo, "", .quiet, if (d.undo.items.len > 0 or (ty != null and ty.?.dirty)) .undo else .none);
        right -= 90;
        if (x.vw > 1080) {
            x.button(v, .{ .x = right - 32, .y = y, .w = 32, .h = 36 }, icons.plus, "", .quiet, .{ .zoom = 1.15 });
            _ = v.text(.{ .x = right - 80, .y = y, .w = 48, .h = 36 }, std.fmt.allocPrint(v.a, "{d:.0}%", .{x.zoom() * 100}) catch "", t.soft, .{ .face = .label, .size = 12, .weight = 500, .at = .center });
            x.button(v, .{ .x = right - 112, .y = y, .w = 32, .h = 36 }, icons.minus, "", .quiet, .{ .zoom = 1.0 / 1.15 });
            right -= 122;
        }
        const room = right - 96;
        const title_w = std.math.clamp(room - tools_w - 20, 0, 320);
        const name = Rect{ .x = 96, .y = y, .w = title_w, .h = 36 };
        if (title_w > 50) {
            if (x.hot(name)) v.fillRound(name, 9, gfx.faded(t.text, 0.08));
            _ = v.text(.{ .x = name.x + 8, .y = y, .w = name.w - 14, .h = 36 }, if (d.note.title.len > 0) d.note.title else "Untitled Note", t.text, .{ .face = .title, .size = 16, .weight = 700 });
            x.zone(name, .rename);
        }

        var px = @max(name.x + title_w + 10, @min((x.vw - tools_w) / 2, right - tools_w));
        const fr = Rect{ .x = px, .y = y, .w = 150, .h = 36 };
        x.button(v, fr, icons.down, font.label, .card, .fonts);
        if (x.popover == .fonts) x.popover_at = fr;
        px += 158;
        x.button(v, .{ .x = px, .y = y, .w = 38, .h = 36 }, null, "B", if (bold) .on else .card, .bold);
        px += 46;
        if (ty) |q| {
            x.button(v, .{ .x = px, .y = y, .w = 32, .h = 36 }, icons.minus, "", .quiet, .{ .size = -4 });
            _ = v.text(.{ .x = px + 32, .y = y, .w = 40, .h = 36 }, std.fmt.allocPrint(v.a, "{d:.0}", .{q.item.fontSize}) catch "", t.text, .{ .face = .label, .size = 13, .weight = 700, .at = .center });
            x.button(v, .{ .x = px + 72, .y = y, .w = 32, .h = 36 }, icons.plus, "", .quiet, .{ .size = 4 });
            px += 112;
        }
        const inks = inksFor(paper);
        const color: i64 = if (ty) |q| q.item.colorArgb else x.inkFor(paper);
        for (inks[0..3], 0..) |ink, i| {
            x.swatch(v, px + 15, y + 18, ink, ink == color, .{ .ink = i });
            px += 32;
        }
        const more = Rect{ .x = px, .y = y, .w = 36, .h = 36 };
        x.button(v, more, icons.down, "", .quiet, .inks);
        if (x.popover == .inks) x.popover_at = more;
    }

    fn swatch(x: *App, v: Canvas, cx: f32, cy: f32, ink: u32, on: bool, action: Action) void {
        v.oval(cx, cy, 10, 10, ink, null);
        v.oval(cx, cy, 10, 10, x.t.border, 1.3);
        if (on) v.oval(cx, cy, 14, 14, x.t.accent, 2.2);
        x.zone(.{ .x = cx - 16, .y = cy - 16, .w = 32, .h = 32 }, action);
    }

    // ------------------------------------------------------------ popovers and dialogs

    fn paintPopover(x: *App, v: Canvas) void {
        const t = x.t;
        // Everything else closes it
        x.zones.clearRetainingCapacity();
        x.zone(.{ .x = 0, .y = 0, .w = x.vw, .h = x.vh }, .cancel);
        const at = x.popover_at;
        switch (x.popover) {
            .none => {},
            .fonts => {
                const r = Rect{ .x = at.x, .y = at.y + 44, .w = 220, .h = 12 + 42 * @as(f32, gfx.offered_fonts) };
                x.sheet(v, r);
                for (gfx.page_fonts[0..gfx.offered_fonts], 0..) |f, i| {
                    const row = Rect{ .x = r.x + 6, .y = r.y + 6 + 42 * @as(f32, @floatFromInt(i)), .w = r.w - 12, .h = 42 };
                    if (x.hot(row)) v.fillRound(row, 8, t.accent_soft);
                    const wide = std.unicode.utf8ToUtf16LeAlloc(v.a, f.label) catch continue;
                    const l = x.g.pageText(wide, f, false, @round(15 / f.capital * 0.72), null) catch continue;
                    defer l.free();
                    v.layout(l, row.x + 12, row.y + (row.h - l.size().h) / 2, t.text, null);
                    x.zone(row, .{ .font = f.id });
                }
            },
            .inks => {
                const d = x.doc orelse return;
                const paper = d.leaves.items[d.current].page.paperColor;
                const r = Rect{ .x = @min(at.x - 80, x.vw - 214), .y = at.y + 44, .w = 200, .h = 128 };
                v.fillRound(.{ .x = r.x + 3, .y = r.y + 3, .w = r.w, .h = r.h }, 13, t.shadow);
                v.fillRound(r, 13, render.paper(paper).bg);
                v.frame(r, 13, t.border, 1.5);
                x.zone(r, .none);
                for (inksFor(paper), 0..) |ink, i| x.swatch(v, r.x + 28 + 36 * @as(f32, @floatFromInt(i % 5)), r.y + 28 + 36 * @as(f32, @floatFromInt(i / 5)), ink, false, .{ .ink = i });
            },
            .profiles => {
                const r = Rect{ .x = at.x, .y = at.y + 44, .w = 200, .h = 12 + 38 * @as(f32, @floatFromInt(x.profiles.len)) };
                x.sheet(v, r);
                for (x.profiles, 0..) |p, i| {
                    const row = Rect{ .x = r.x + 6, .y = r.y + 6 + 38 * @as(f32, @floatFromInt(i)), .w = r.w - 12, .h = 38 };
                    if (x.hot(row) or eql(u8, p.id, x.profile().id)) v.fillRound(row, 8, t.accent_soft);
                    _ = v.text(.{ .x = row.x + 12, .y = row.y, .w = row.w - 20, .h = row.h }, p.name, t.text, .{ .weight = 600 });
                    x.zone(row, .{ .profile = p.id });
                }
            },
        }
    }

    fn sheet(x: *App, v: Canvas, r: Rect) void {
        v.fillRound(.{ .x = r.x + 4, .y = r.y + 4, .w = r.w, .h = r.h }, 15, x.t.shadow);
        v.fillRound(r, 15, x.t.card);
        v.frame(r.inset(0.75), 14.5, x.t.border, 1.5);
        x.zone(r, .none);
    }

    fn paintDialog(x: *App, v: Canvas) !void {
        const t = x.t;
        x.zones.clearRetainingCapacity();
        x.zone(.{ .x = 0, .y = 0, .w = x.vw, .h = x.vh }, .cancel);
        v.fill(.{ .x = 0, .y = 0, .w = x.vw, .h = x.vh }, 0x73100C08);
        const wd: f32 = @min(460, x.vw - 20);
        x.work.lock.lock();
        const said = try v.a.dupe(u8, if (x.work.asked or x.work.state == .failed or x.work.state == .offline or x.work.state == .busy) x.work.message else "");
        const email = try v.a.dupe(u8, x.work.email);
        const busy = x.work.state == .busy;
        const needs_domain = x.work.needs_domain;
        const last = x.work.last_sync;
        x.work.lock.unlock();
        const ht: f32 = switch (x.dialog) {
            .none => return,
            .account => if (email.len > 0) 250 else if (needs_domain) 520 else 470,
            .create => |k| if (k.kind == .book) 372 else 310,
            .rename_note, .rename_book => 190,
            else => 200,
        };
        const r = Rect{ .x = (x.vw - wd) / 2, .y = @max(6, (x.vh - ht) / 2), .w = wd, .h = ht };
        x.sheet(v, r);
        const in = r.inset(26);
        var y = in.y;
        const head: []const u8 = switch (x.dialog) {
            .none => "",
            .account => if (email.len > 0) "Your account" else "See your notes from the tablet",
            .create => |k| switch (k.kind) {
                .note => "New note",
                .canvas => "New canvas",
                .book => "New notebook",
            },
            .rename_note => "Rename note",
            .rename_book => "Rename notebook",
            .delete_note => "Delete this note?",
            .delete_book => "Delete this notebook?",
            .delete_page => "Delete this page?",
        };
        _ = v.text(.{ .x = in.x, .y = y, .w = in.w, .h = 28 }, head, t.text, .{ .face = .title, .size = 20, .weight = 700 });
        y += 40;
        const foot = Rect{ .x = in.x, .y = in.y + in.h - 40, .w = in.w, .h = 40 };
        const ok = Rect{ .x = foot.x + foot.w - 130, .y = foot.y, .w = 130, .h = 40 };
        const no = Rect{ .x = ok.x - 100, .y = foot.y, .w = 92, .h = 40 };
        switch (x.dialog) {
            .none => {},
            .account => |k| if (email.len > 0) {
                _ = v.text(.{ .x = in.x, .y = y, .w = in.w, .h = 24 }, email, t.text, .{ .size = 15, .weight = 600 });
                y += 32;
                const words = if (said.len > 0) said else if (last > 0) try std.fmt.allocPrint(v.a, "Synced {s}. Changes here and on your tablet meet in the same account.", .{try dateText(v.a, last * 1000)}) else "Changes here and on your tablet meet in the same account.";
                _ = v.text(.{ .x = in.x, .y = y, .w = in.w, .h = 60 }, words, t.soft, .{ .size = 13.5, .wrap = true });
                x.button(v, .{ .x = foot.x, .y = foot.y, .w = 110, .h = 40 }, null, "Sign out", .quiet, .sign_out);
                x.button(v, ok, icons.sync, if (busy) "Syncing" else "Sync now", .accent, if (busy) .none else .sync);
            } else {
                y += v.text(.{ .x = in.x, .y = y, .w = in.w, .h = 50 }, "Use the same account as in the Android app. Both then show the same notes.", t.soft, .{ .size = 13.5, .wrap = true }) + 14;
                x.button(v, .{ .x = in.x, .y = y, .w = in.w, .h = 44 }, null, "Continue with Google", .accent, if (busy) .none else .google);
                y += 60;
                v.fill(.{ .x = in.x, .y = y, .w = in.w, .h = 1.5 }, t.line);
                y += 14;
                try x.field(v, 1, .{ .x = in.x, .y = y, .w = in.w, .h = 42 }, "Email", null, false);
                y += 50;
                try x.field(v, 2, .{ .x = in.x, .y = y, .w = in.w, .h = 42 }, "Password", null, true);
                y += 52;
                x.button(v, .{ .x = in.x, .y = y, .w = 124, .h = 40 }, null, if (k.create) "Create account" else "Sign in", .card, if (busy) .none else .confirm);
                x.button(v, .{ .x = in.x + 130, .y = y, .w = 172, .h = 40 }, null, "Email a password link", .quiet, if (busy) .none else .password_link);
                x.button(v, .{ .x = in.x + in.w - 104, .y = y, .w = 104, .h = 40 }, null, if (k.create) "Have account" else "New account", .quiet, .register);
                y += 52;
                _ = v.text(.{ .x = in.x, .y = y, .w = in.w, .h = 70 }, if (said.len > 0) said else "You only have Google? Type its email and choose \"Email a password link\" to get a password as well.", if (said.len > 0 and !busy) t.accent else t.soft, .{ .size = 13, .wrap = true });
                if (needs_domain) x.button(v, .{ .x = in.x, .y = foot.y, .w = 200, .h = 40 }, null, "Open Firebase settings", .card, .firebase_console);
                x.button(v, .{ .x = foot.x + foot.w - 80, .y = foot.y, .w = 80, .h = 40 }, null, "Close", .quiet, .cancel);
            },
            .create => |k| {
                try x.field(v, 1, .{ .x = in.x, .y = y, .w = in.w, .h = 42 }, if (k.kind == .book) "Name of the notebook" else "Title", null, false);
                y += 56;
                for (model.papers, 0..) |p, i| {
                    const b = Rect{ .x = in.x + 62 * @as(f32, @floatFromInt(i)), .y = y, .w = 54, .h = 38 };
                    v.fillRound(b, 9, render.paper(p).bg);
                    v.frame(b, 9, if (k.paper == i) t.accent else t.line, if (k.paper == i) 3 else 1.5);
                    x.zone(b, .{ .pick_paper = i });
                }
                y += 50;
                for ([_][]const u8{ "Blank", "Dotted", "Ruled", "Grid" }, 0..) |n, i| x.button(v, .{ .x = in.x + (in.w + 8) / 4 * @as(f32, @floatFromInt(i)), .y = y, .w = (in.w + 8) / 4 - 8, .h = 38 }, null, n, if (k.template == i) .on else .quiet, .{ .pick_template = i });
                y += 52;
                if (k.kind == .book) for (cover_colors, 0..) |col, i| x.swatch(v, in.x + 18 + 38 * @as(f32, @floatFromInt(i)), y + 16, parseHex(col), k.cover == i, .{ .pick_cover = i });
                x.button(v, no, null, "Cancel", .quiet, .cancel);
                x.button(v, ok, null, "Create", .accent, .confirm);
            },
            .rename_note, .rename_book => {
                try x.field(v, 1, .{ .x = in.x, .y = y, .w = in.w, .h = 42 }, "Title", null, false);
                x.button(v, no, null, "Cancel", .quiet, .cancel);
                x.button(v, ok, null, "Rename", .accent, .confirm);
            },
            .delete_note, .delete_book, .delete_page => {
                const words: []const u8 = switch (x.dialog) {
                    .delete_note => |id| try std.fmt.allocPrint(v.a, "\"{s}\" disappears here and on your tablet.", .{for (x.notes) |n| {
                        if (eql(u8, n.id, id)) break model.take(n.title, 60);
                    } else ""}),
                    .delete_book => |id| try std.fmt.allocPrint(v.a, "\"{s}\" and everything in it disappears here and on your tablet.", .{for (x.books) |n| {
                        if (eql(u8, n.id, id)) break model.take(n.title, 60);
                    } else ""}),
                    else => "It is deleted here and on your tablet. This cannot be undone.",
                };
                _ = v.text(.{ .x = in.x, .y = y, .w = in.w, .h = 60 }, words, t.soft, .{ .size = 14, .wrap = true });
                x.button(v, no, null, "Cancel", .quiet, .cancel);
                x.button(v, ok, null, "Delete", .danger, .confirm);
            },
        }
    }

    // ------------------------------------------------------------ doing things

    fn do(x: *App, action: Action) !void {
        const was = x.popover;
        x.popover = .none;
        defer x.repaint();
        switch (action) {
            .none => x.popover = was,
            .open_note => |id| try x.openNote(try x.frame.allocator().dupe(u8, id)),
            .open_book => |id| try x.openBook(id),
            .tab => |i| {
                x.tab = i;
                x.lib_scroll = 0;
            },
            .theme => {
                x.set.dark = !x.set.dark;
                x.darkFrame();
                x.saveSettings();
            },
            .sync => x.work.add(.sync),
            .account => x.showDialog(.{ .account = .{} }, ""),
            .profiles => {
                x.popover = if (was == .profiles) .none else .profiles;
                for (x.zones.items) |z| if (z.action == .profiles) {
                    x.popover_at = z.r;
                };
            },
            .profile => |id| {
                x.set.profile = try gpa.dupe(u8, id);
                x.lib_scroll = 0;
                x.saveSettings();
            },
            .create => |k| x.showDialog(.{ .create = .{ .kind = k, .template = if (k == .note) 2 else 3 } }, ""),
            .quick => {
                const a = x.frame.allocator();
                try x.createNote(try std.fmt.allocPrint(a, "Quick Note · {s}", .{try dateText(a, now())}), "lined", "white", null, true);
            },
            .delete_note => |id| x.showDialog(.{ .delete_note = try gpa.dupe(u8, id) }, ""),
            .delete_book => |id| x.showDialog(.{ .delete_book = try gpa.dupe(u8, id) }, ""),
            .delete_page => |id| x.showDialog(.{ .delete_page = try gpa.dupe(u8, id) }, ""),
            .rename_book => |id| for (x.books) |b| if (eql(u8, b.id, id)) {
                x.showDialog(.{ .rename_book = try gpa.dupe(u8, id) }, b.title);
                break;
            },
            .rename => {
                x.endTyping();
                x.showDialog(.rename_note, x.doc.?.note.title);
            },
            .back => x.closeNote(),
            .undo => try x.undoStep(true),
            .redo => try x.undoStep(false),
            .fonts => x.popover = if (was == .fonts) .none else .fonts,
            .inks => x.popover = if (was == .inks) .none else .inks,
            .font => |id| {
                x.set.font = gfx.pageFont(id).id;
                if (x.doc.?.typing) |*ty| {
                    // As large as before, although every font has other proportions
                    const l = x.leaf(ty.page_id) orelse return;
                    const usual = @abs(ty.item.fontSize - newSize(l, fontOf(ty))) < 0.5;
                    ty.item.fontSize = if (usual) newSize(l, gfx.pageFont(id)) else std.math.clamp(@round(ty.item.fontSize * fontOf(ty).capital / gfx.pageFont(id).capital), 20, 240);
                    ty.item.fontId = x.set.font;
                }
                x.restyle();
                x.saveSettings();
            },
            .bold => {
                x.set.bold = !(if (x.doc.?.typing) |ty| ty.item.bold else x.set.bold);
                if (x.doc.?.typing) |*ty| ty.item.bold = x.set.bold;
                x.restyle();
                x.saveSettings();
            },
            .size => |by| if (x.doc.?.typing) |*ty| {
                ty.item.fontSize = std.math.clamp(ty.item.fontSize + by, 20, 240);
                x.restyle();
            },
            .ink => |i| {
                x.set.ink = i;
                const d = x.doc.?;
                if (d.typing) |*ty| if (x.leaf(ty.page_id)) |l| {
                    ty.item.colorArgb = x.inkFor(l.page.paperColor);
                    ty.item.rainbow = false;
                    x.restyle();
                };
                x.saveSettings();
            },
            .zoom => |by| x.zoomBy(by, x.vw / 2, x.vh / 2),
            .sidebar => {
                x.set.sidebar = !x.set.sidebar;
                x.saveSettings();
            },
            .add_page => try x.addPage(false),
            .add_canvas => try x.addPage(true),
            .maximize => |id| try x.maximize(id),
            .leave_full => x.leaveFull(),
            .go_page => |i| {
                x.endTyping();
                x.goTo(i);
            },
            .grab_text => {},
            .delete_text => if (x.doc.?.typing) |*ty| {
                try ty.edit.set("");
                ty.dirty = true;
                x.endTyping();
            },
            .field => |i| x.focus = i,
            .pick_paper => |i| x.dialog.create.paper = i,
            .pick_template => |i| x.dialog.create.template = i,
            .pick_cover => |i| x.dialog.create.cover = i,
            .confirm => try x.confirm(),
            .cancel => if (was == .none) x.hideDialog(),
            .google => x.work.add(.google),
            .firebase_console => {
                var buf: [200]u8 = undefined;
                google.open(try std.fmt.bufPrint(&buf, "https://console.firebase.google.com/project/{s}/authentication/settings", .{x.work.client.config.project}));
            },
            .password_link => x.work.add(.{ .password_link = try trimmed(x.frame.allocator(), x.fields[1]) }),
            .register => x.dialog.account.create = !x.dialog.account.create,
            .sign_out => {
                x.closeNote();
                x.work.add(.sync); // What is not in the cloud yet goes there first
                x.work.add(.sign_out);
                x.hideDialog();
            },
        }
    }

    fn showDialog(x: *App, d: Dialog, words: []const u8) void {
        if (x.doc != null) x.endTyping();
        x.dialog = d;
        x.fields[1].set(words) catch {};
        x.fields[1].anchor = 0;
        x.fields[2].set("") catch {};
        x.focus = 1;
        x.caret_on = true;
    }

    fn hideDialog(x: *App) void {
        x.dialog = .none;
        x.focus = null;
        x.fields[2].set("") catch {};
    }

    fn confirm(x: *App) !void {
        const a = x.frame.allocator();
        const words = try trimmed(a, x.fields[1]);
        const d = x.dialog;
        switch (d) {
            .none => return,
            .account => |k| {
                x.work.lock.lock();
                const in = x.work.email.len > 0;
                x.work.lock.unlock();
                if (!in) x.work.add(.{ .sign_in = .{ .email = words, .password = try x.fields[2].text(a), .create = k.create } });
                return;
            },
            .create => |k| {
                const template = model.templates[k.template];
                const paper = model.papers[k.paper];
                switch (k.kind) {
                    .note => try x.createNote(if (words.len > 0) words else "Untitled Note", template, paper, null, true),
                    .canvas => try x.createNote(if (words.len > 0) words else "Untitled Canvas", template, paper, null, false),
                    .book => {
                        const id = try model.ownId(a, x.profile().id);
                        try x.store.putNotebook(.{ .id = id, .title = if (words.len > 0) words else "Untitled Notebook", .colorHex = cover_colors[k.cover], .paperTemplate = template, .paperColor = paper, .createdAt = now(), .updatedAt = now() });
                        x.refresh();
                        x.work.add(.sync);
                    },
                }
            },
            .rename_note => {
                var n = try x.store.getNote(a, x.doc.?.note.id) orelse return;
                n.title = words;
                n.updatedAt = @max(now(), n.updatedAt + 1);
                try x.store.putNote(n);
                x.work.add(.{ .push = n.id });
                try x.reload();
                x.showTitle();
            },
            .rename_book => |id| for (try x.store.copyNotebooks(a)) |b| if (eql(u8, b.id, id) and words.len > 0) {
                var n = b;
                n.title = words;
                n.updatedAt = @max(now(), n.updatedAt + 1);
                try x.store.putNotebook(n);
                x.work.add(.sync);
            },
            .delete_note => |id| {
                try x.archive(a, id);
                x.work.add(.{ .push = id });
            },
            .delete_book => |id| {
                for (try x.store.copyNotebooks(a)) |b| if (eql(u8, b.id, id)) {
                    var n = b;
                    n.archived = true;
                    n.updatedAt = @max(now(), n.updatedAt + 1);
                    try x.store.putNotebook(n);
                };
                for (try x.store.copyNotes(a)) |n| if (n.notebookId) |b| if (eql(u8, b, id)) try x.archive(a, n.id);
                x.work.add(.sync);
            },
            .delete_page => |id| try x.deletePage(id),
        }
        x.hideDialog();
    }

    fn archive(x: *App, a: Allocator, id: []const u8) !void {
        var n = try x.store.getNote(a, id) orelse return;
        n.archived = true;
        n.updatedAt = @max(now(), n.updatedAt + 1);
        try x.store.putNote(n);
    }

    fn openBook(x: *App, id: []const u8) !void {
        if (x.latestIn(id)) |n| return x.openNote(try x.frame.allocator().dupe(u8, n.id));
        for (x.books) |b| if (eql(u8, b.id, id)) return x.createNote(b.title, b.paperTemplate, b.paperColor, b.id, false);
    }

    fn createNote(x: *App, name: []const u8, template: []const u8, paper: []const u8, book: ?[]const u8, single: bool) !void {
        const a = x.frame.allocator();
        const id = try model.ownId(a, x.profile().id);
        try x.store.savePage(id, .{ .id = try model.newId(a), .paperTemplate = template, .paperColor = paper, .aspectRatio = "a4", .updatedAt = now(), .content = try model.emptyContent(a, "a4", null, null, false) });
        try x.store.putNote(.{ .id = id, .notebookId = book, .title = name, .paperTemplate = template, .paperColor = paper, .createdAt = now(), .updatedAt = now(), .singlePageNote = single });
        try x.openNote(id);
        x.doc.?.unsent = true;
        try x.beginBelow();
    }

    fn zoom(x: *App) f32 {
        return if (x.fullLeaf() != null) x.doc.?.full_scale / usual_scale else x.set.zoom;
    }

    /// What is at this place of the window stays there.
    fn zoomBy(x: *App, by: f32, across: f32, around: f32) void {
        const d = x.doc orelse return;
        if (x.fullLeaf() != null) {
            const s = std.math.clamp(@round(x.zoom() * by * 100) / 100, 0.25, 3.5) * usual_scale;
            d.pan_x += across / d.full_scale - across / s;
            d.pan_y += (around - bar_h) / d.full_scale - (around - bar_h) / s;
            d.full_scale = s;
            return;
        }
        const old = x.set.zoom;
        x.set.zoom = std.math.clamp(@round(old * by * 100) / 100, 0.4, 3);
        const mid = around - bar_h;
        d.scroll = @max(0, (d.scroll + mid) * x.set.zoom / old - mid);
        x.saveSettings();
    }

    fn saveSettings(x: *App) void {
        const text = std.json.stringifyAlloc(gpa, x.set, .{}) catch return;
        defer gpa.free(text);
        x.root.writeFile(.{ .sub_path = "settings.json", .data = text }) catch {};
    }

    fn darkFrame(x: *App) void {
        const on: c.BOOL = @intFromBool(x.set.dark);
        _ = w.DwmSetWindowAttribute(x.hwnd, 20, &on, 4);
        const col: u32 = if (x.set.dark) 0x1C2128 else 0xCAE2ED; // The color of the bar, as BGR
        _ = w.DwmSetWindowAttribute(x.hwnd, 35, &col, 4);
    }

    // ------------------------------------------------------------ mouse

    fn find(x: *App, px: f32, py: f32) ?Zone {
        var i = x.zones.items.len;
        while (i > 0) {
            i -= 1;
            if (x.zones.items[i].r.has(px, py)) return x.zones.items[i];
        }
        return null;
    }

    fn press(x: *App, z: Zone) void {
        x.pressed = z;
        switch (x.pressed.?.action) {
            inline else => |*v| if (@TypeOf(v.*) == []const u8) {
                if (v.len > x.pressed_id.len) {
                    x.pressed = null;
                    return;
                }
                @memcpy(x.pressed_id[0..v.len], v.*);
                v.* = x.pressed_id[0..v.len];
            },
        }
    }

    fn mouseDown(x: *App, double: bool) !void {
        _ = c.SetCapture(x.hwnd);
        const shift = c.GetKeyState(c.VK_SHIFT) < 0;
        if (x.find(x.mx, x.my)) |z| {
            x.press(z);
            switch (z.action) {
                .field => |i| {
                    x.focus = i;
                    if (x.doc != null and i == 0) x.focus = null;
                    if (double) {
                        x.fields[i].anchor = 0;
                        x.fields[i].caret = x.fields[i].buf.items.len;
                    } else x.fields[i].moveTo(try x.fieldHit(i), shift);
                    x.drag = .field;
                },
                .grab_text => if (x.doc.?.typing) |*ty| if (x.leaf(ty.page_id)) |l| {
                    const p = l.toPage(x.mx, x.my);
                    x.drag = .{ .text = .{ .dx = ty.item.x - p.x, .dy = ty.item.baselineY - p.y } };
                },
                else => {},
            }
            return x.repaint();
        }
        if (x.doc == null) {
            x.focus = null;
            return x.repaint();
        }
        try x.clickPage(double, shift);
        x.repaint();
    }

    fn fieldHit(x: *App, i: usize) !usize {
        const shown = try x.frame.allocator().dupe(u16, x.fields[i].buf.items);
        if (i == 2) @memset(shown, 0x2022);
        const l = try x.g.uiText(shown, .body, 400, 14, 1e5, false);
        defer l.free();
        const b = x.field_boxes[i];
        const shift = @min(0, b.w - 6 - l.at(x.fields[i].caret).x);
        return l.near(x.mx - b.x - shift, 5);
    }

    fn typingHit(x: *App, ty: *Typing, l: *const Leaf) !usize {
        const lay = try x.typingLayout(ty);
        defer lay.free();
        const p = l.toPage(x.mx, x.my);
        const top = ty.item.baselineY - fontOf(ty).ascent * render.textSize(ty.item);
        const pos = lay.near(p.x - ty.item.x, p.y - top);
        // Behind a line break is already the next line
        const e = &ty.edit;
        return if (pos > 0 and pos <= e.buf.items.len and lay.at(pos).y > lay.at(pos - 1).y and p.y - top < lay.at(pos).y) pos - 1 else pos;
    }

    fn clickPage(x: *App, double: bool, shift: bool) !void {
        const d = x.doc.?;
        if (d.typing) |*ty| if (x.leaf(ty.page_id)) |l| if ((try x.typingBox(ty, l)).inset(-7).has(x.mx, x.my)) {
            const pos = try x.typingHit(ty, l);
            if (double) {
                ty.edit.anchor = ty.edit.wordLeft(pos);
                ty.edit.caret = pos;
                while (ty.edit.caret < ty.edit.buf.items.len and ty.edit.buf.items[ty.edit.caret] > ' ' and ty.edit.buf.items[ty.edit.caret] != edits.soft) ty.edit.caret += 1;
            } else {
                ty.edit.moveTo(pos, shift);
                x.drag = .select;
            }
            x.caret_on = true;
            return;
        };
        x.endTyping();
        for (d.leaves.items, 0..) |*l, i| {
            if (!l.box.has(x.mx, x.my)) continue;
            d.current = i;
            const p = l.toPage(x.mx, x.my);
            var k = l.content.texts.len;
            while (k > 0) {
                k -= 1;
                const t = l.content.texts[k];
                if (!render.textBox(&x.g, x.frame.allocator(), t).inset(-6).has(p.x, p.y)) continue;
                try x.beginOld(l, t);
                const ty = &d.typing.?;
                ty.edit.moveTo(try x.typingHit(ty, l), false);
                x.drag = .select;
                return;
            }
            if (x.fullLeaf() != null) {
                x.drag = .{ .pan = .{ .mx = x.mx, .my = x.my, .x = d.pan_x, .y = d.pan_y } };
                return;
            }
            const font = gfx.pageFont(x.set.font);
            return x.beginNew(l, p.x, onRule(l, p.y + font.usualSize() * 0.3));
        }
    }

    fn mouseMove(x: *App) !void {
        switch (x.drag) {
            .none => {},
            .field => if (x.focus) |i| x.fields[i].moveTo(try x.fieldHit(i), true),
            .pan => |*g| if (x.doc) |d| {
                if (@abs(x.mx - g.mx) + @abs(x.my - g.my) > 5) g.moved = true;
                if (g.moved) {
                    d.pan_x = g.x;
                    d.pan_y = g.y;
                    x.pan(g.mx - x.mx, g.my - x.my);
                }
            },
            .select => if (x.doc) |d| if (d.typing) |*ty| if (x.leaf(ty.page_id)) |l| ty.edit.moveTo(try x.typingHit(ty, l), true),
            .text => |g| if (x.doc) |d| if (d.typing) |*ty| if (x.leaf(ty.page_id)) |l| {
                const p = l.toPage(x.mx, x.my);
                ty.item.x = p.x + g.dx;
                ty.item.baselineY = p.y + g.dy;
                if (!l.content.unlimitedCanvas) {
                    ty.item.x = std.math.clamp(ty.item.x, 4, l.size.w - 80);
                    ty.item.baselineY = std.math.clamp(onRule(l, ty.item.baselineY), 40, l.size.h - 10);
                    const box = render.textBox(&x.g, x.frame.allocator(), ty.item);
                    ty.width = @max(@min(ty.width, box.w + 2), l.size.w - ty.item.x - 36);
                }
                ty.dirty = true;
            },
        }
        x.repaint();
    }

    fn mouseUp(x: *App) !void {
        _ = c.ReleaseCapture();
        const drag = x.drag;
        const pressed = x.pressed;
        x.drag = .none;
        x.pressed = null;
        if (drag == .text) return x.typed();
        // Pressed and let go in the same place of a maximized canvas: that is where to type
        if (drag == .pan and !drag.pan.moved) if (x.fullLeaf()) |l| {
            const p = l.toPage(x.mx, x.my);
            try x.beginNew(l, p.x, p.y + gfx.pageFont(x.set.font).usualSize() * 0.3);
        };
        if (drag != .none) return x.repaint();
        const z = pressed orelse return;
        if (z.r.has(x.mx, x.my)) try x.do(z.action);
    }

    fn panWheel(x: *App, delta: f32, sideways: bool) void {
        if (sideways) x.pan(-delta, 0) else x.pan(0, -delta);
        x.repaint();
    }

    fn wheel(x: *App, delta: f32, ctrl: bool, sideways: bool) void {
        if (x.dialog != .none) return;
        if (x.doc) |d| {
            if (x.fullLeaf() != null and !ctrl) return x.panWheel(delta, sideways);
            if (sideways) d.side_shift -= delta else if (ctrl) x.zoomBy(if (delta > 0) 1.1 else 1.0 / 1.1, x.mx, x.my) else if (x.mx < x.sideWidth()) d.side_scroll -= delta else d.scroll = @max(0, d.scroll - delta);
        } else x.lib_scroll = @max(0, x.lib_scroll - delta);
        x.repaint();
    }

    // ------------------------------------------------------------ keyboard

    /// What the keys go to.
    fn target(x: *App) ?*edits.Edit {
        if (x.focus) |i| return &x.fields[i];
        if (x.doc) |d| if (d.typing) |*ty| return &ty.edit;
        return null;
    }

    fn changed(x: *App) void {
        x.caret_on = true;
        if (x.focus == null) x.typed() else {
            x.lib_scroll = 0;
            x.repaint();
        }
    }

    fn char(x: *App, ch: u16) !void {
        if (ch < 32 or ch == 127) return;
        if (x.target() == null) {
            if (x.doc == null) {
                if (ch == ' ') return;
                x.focus = 0; // Typing in the library searches
            } else try x.beginBelow();
        }
        try (x.target() orelse return).insert(&.{ch});
        x.changed();
    }

    fn key(x: *App, k: c.WPARAM) !void {
        const ctrl = c.GetKeyState(c.VK_CONTROL) < 0 and c.GetKeyState(c.VK_MENU) >= 0;
        const shift = c.GetKeyState(c.VK_SHIFT) < 0;
        const a = x.frame.allocator();
        if (ctrl) switch (k) {
            'Z' => return x.do(if (shift) .redo else .undo),
            'Y' => return x.do(.redo),
            'N' => if (x.dialog == .none) return x.do(.quick),
            'F' => if (x.doc == null and x.dialog == .none) {
                x.focus = 0;
                return x.repaint();
            },
            'B' => if (x.doc != null and x.dialog == .none) return x.do(.bold),
            'S' => {
                x.saveTyping();
                return x.work.add(.sync);
            },
            c.VK_OEM_PLUS, c.VK_ADD => return x.do(.{ .zoom = 1.15 }),
            c.VK_OEM_MINUS, c.VK_SUBTRACT => return x.do(.{ .zoom = 1.0 / 1.15 }),
            '0' => return x.do(.{ .zoom = 1 / x.zoom() }),
            'V' => {
                const pasted = try x.clipboard(a) orelse return;
                if (x.target() == null) if (x.doc != null) try x.beginBelow() else return;
                try x.target().?.insert(try edits.cleaned(a, pasted, x.focus != null));
                return x.changed();
            },
            else => {},
        };
        if (k == c.VK_ESCAPE) {
            if (x.popover != .none) x.popover = .none else if (x.dialog != .none) x.hideDialog() else if (x.focus != null) {
                try x.fields[0].set("");
                x.focus = null;
            } else if (x.doc) |d| {
                if (d.typing != null) x.endTyping() else if (x.fullLeaf() != null) x.leaveFull() else x.closeNote();
            }
            return x.repaint();
        }
        if (k == c.VK_RETURN and x.dialog != .none) return x.do(.confirm);
        if (k == c.VK_TAB and x.dialog == .account) {
            x.focus = if (x.focus == 1) 2 else 1;
            return x.repaint();
        }
        if (k == c.VK_F5) return x.work.add(.sync);
        const e = x.target() orelse {
            const page = x.vh - bar_h - 60;
            if (x.fullLeaf() != null and x.dialog == .none) switch (k) {
                c.VK_HOME => {
                    x.wholeCanvas();
                    return x.repaint();
                },
                c.VK_END => return,
                c.VK_LEFT => return x.panWheel(60, true),
                c.VK_RIGHT => return x.panWheel(-60, true),
                else => {},
            };
            switch (k) {
                c.VK_NEXT => x.wheel(-page, false, false),
                c.VK_PRIOR => x.wheel(page, false, false),
                c.VK_DOWN => x.wheel(-60, false, false),
                c.VK_UP => x.wheel(60, false, false),
                c.VK_HOME => x.wheel(1e7, false, false),
                c.VK_END => x.wheel(-1e7, false, false),
                c.VK_RETURN => if (x.doc != null) {
                    try x.beginBelow();
                    x.repaint();
                },
                else => {},
            }
            return;
        };
        const n = e.buf.items.len;
        switch (k) {
            c.VK_LEFT, c.VK_RIGHT => {
                const right = k == c.VK_RIGHT;
                if (e.caret != e.anchor and !shift and !ctrl) {
                    e.moveTo(if (right) e.to() else e.from(), false);
                } else if (ctrl) e.moveTo(if (right) e.wordRight(e.caret) else e.wordLeft(e.caret), shift) else {
                    // By what looks like one letter, which in Telugu or Hindi can be several
                    const l = if (x.focus == null) try x.typingLayout(&x.doc.?.typing.?) else try x.g.uiText(e.buf.items, .body, 400, 14, 1e5, false);
                    defer l.free();
                    if (right and e.caret < n) {
                        const hit = l.at(e.caret);
                        e.moveTo(@max(e.caret + 1, hit.from + hit.len), shift);
                    } else if (!right and e.caret > 0) e.moveTo(@min(e.caret - 1, l.at(e.caret - 1).from), shift);
                }
            },
            c.VK_HOME => e.moveTo(if (ctrl) 0 else e.lineStart(e.caret), shift),
            c.VK_END => e.moveTo(if (ctrl) n else e.lineEnd(e.caret), shift),
            c.VK_UP, c.VK_DOWN => if (x.focus == null) {
                const l = try x.typingLayout(&x.doc.?.typing.?);
                defer l.free();
                const at = l.at(e.caret);
                const y = if (k == c.VK_UP) at.y - at.h / 2 else at.y + at.h * 1.5;
                if (y < 0) e.moveTo(0, shift) else if (y > l.size().h) e.moveTo(n, shift) else {
                    const pos = l.near(at.x, y);
                    e.moveTo(if (pos > 0 and l.at(pos).y > y) pos - 1 else pos, shift);
                }
            },
            c.VK_BACK => {
                if (n == 0) return;
                try e.delete(if (ctrl) e.wordLeft(e.caret) else e.before(e.caret));
                return x.changed();
            },
            c.VK_DELETE => {
                if (e.caret == e.anchor and e.caret == n) return;
                const l = try x.g.uiText(e.buf.items, .body, 400, 14, 1e5, false);
                defer l.free();
                const hit = l.at(e.caret);
                try e.delete(if (ctrl) e.wordRight(e.caret) else @min(n, @max(e.caret + 1, hit.from + hit.len)));
                return x.changed();
            },
            c.VK_RETURN => if (x.focus == null) {
                try e.insert(&.{'\n'});
                return x.changed();
            },
            c.VK_TAB => if (x.focus == null) {
                try e.insert(&.{ ' ', ' ', ' ', ' ' });
                return x.changed();
            },
            'A' => if (ctrl) {
                e.anchor = 0;
                e.caret = n;
            },
            'C', 'X' => if (ctrl and e.caret != e.anchor and x.focus != 2) {
                try x.toClipboard(a, e.selected());
                if (k == 'X') {
                    try e.delete(e.caret);
                    return x.changed();
                }
            },
            else => return,
        }
        x.caret_on = true;
        if (x.focus == null) x.showCaret();
        x.repaint();
    }

    fn clipboard(x: *App, a: Allocator) !?[]const u16 {
        if (c.OpenClipboard(x.hwnd) == 0) return null;
        defer _ = c.CloseClipboard();
        const h = c.GetClipboardData(c.CF_UNICODETEXT) orelse return null;
        const p: [*:0]const u16 = @ptrCast(@alignCast(c.GlobalLock(h) orelse return null));
        defer _ = c.GlobalUnlock(h);
        return try a.dupe(u16, std.mem.span(p));
    }

    fn toClipboard(x: *App, a: Allocator, wide: []const u16) !void {
        const text = try std.unicode.utf8ToUtf16LeAlloc(a, try std.mem.replaceOwned(u8, a, try edits.plain(a, wide), "\n", "\r\n"));
        const h = c.GlobalAlloc(c.GMEM_MOVEABLE, (text.len + 1) * 2) orelse return;
        const p: [*]u16 = @ptrCast(@alignCast(c.GlobalLock(h) orelse return));
        @memcpy(p[0..text.len], text);
        p[text.len] = 0;
        _ = c.GlobalUnlock(h);
        if (c.OpenClipboard(x.hwnd) == 0) return;
        defer _ = c.CloseClipboard();
        _ = c.EmptyClipboard();
        _ = c.SetClipboardData(c.CF_UNICODETEXT, h);
    }

    fn timer(x: *App, id: c.WPARAM) void {
        switch (id) {
            timer_save => {
                _ = c.KillTimer(x.hwnd, timer_save);
                x.saveTyping();
            },
            timer_push => {
                _ = c.KillTimer(x.hwnd, timer_push);
                if (x.doc) |d| if (d.unsent) {
                    d.unsent = false;
                    x.work.add(.{ .push = d.note.id });
                };
            },
            timer_sync => if (c.IsIconic(x.hwnd) == 0) x.work.add(.sync),
            timer_blink => {
                if (x.target() == null) return;
                x.caret_on = !x.caret_on;
            },
            else => {},
        }
        x.repaint();
    }

    /// Stores everything, and gives the cloud a moment to take it.
    fn close(x: *App) void {
        x.closeNote();
        var p = c.WINDOWPLACEMENT{ .length = @sizeOf(c.WINDOWPLACEMENT) };
        if (c.GetWindowPlacement(x.hwnd, &p) != 0) {
            var at: c.RECT = undefined;
            if (c.IsIconic(x.hwnd) == 0 and c.GetWindowRect(x.hwnd, &at) != 0) {
                x.set.x = at.left;
                x.set.y = at.top;
            }
            x.set.maximized = p.showCmd == c.SW_SHOWMAXIMIZED;
            x.set.width = @intFromFloat(@as(f32, @floatFromInt(p.rcNormalPosition.right - p.rcNormalPosition.left)) / x.scale);
            x.set.height = @intFromFloat(@as(f32, @floatFromInt(p.rcNormalPosition.bottom - p.rcNormalPosition.top)) / x.scale);
        }
        x.saveSettings();
        _ = c.ShowWindow(x.hwnd, c.SW_HIDE);
        for (0..80) |_| {
            if (x.work.isDone()) break;
            std.time.sleep(100 * std.time.ns_per_ms);
        }
        _ = c.DestroyWindow(x.hwnd);
    }
};

// ---------------------------------------------------------------- small things

fn now() i64 {
    return std.time.milliTimestamp();
}

fn trimmed(a: Allocator, e: edits.Edit) ![]const u8 {
    return std.mem.trim(u8, try e.text(a), " \t\n");
}

fn parseHex(s: []const u8) Color {
    const digits = std.mem.trimLeft(u8, s, "#");
    const v = std.fmt.parseInt(u32, digits, 16) catch return 0xFF1E3A8A;
    return 0xFF000000 | (v & 0xFFFFFF);
}

fn luma(col: Color) u32 {
    return (((col >> 16) & 0xFF) * 54 + ((col >> 8) & 0xFF) * 183 + (col & 0xFF) * 19) >> 8;
}

/// Without a difference between large and small letters, in every script.
fn contains(a: Allocator, all: []const u8, part: []const u8) bool {
    const x = std.unicode.utf8ToUtf16LeAlloc(a, all) catch return false;
    const y = std.unicode.utf8ToUtf16LeAlloc(a, part) catch return false;
    if (x.len == 0) return false;
    _ = c.CharLowerBuffW(x.ptr, @intCast(x.len));
    _ = c.CharLowerBuffW(y.ptr, @intCast(y.len));
    return std.mem.indexOf(u16, x, y) != null;
}

/// "Dec 28, 7:33 PM", in the time zone of this computer.
fn dateText(a: Allocator, ms: i64) ![]const u8 {
    const ticks: u64 = @intCast(@max(0, ms + 11644473600000) * 10000);
    const ft = c.FILETIME{ .dwLowDateTime = @truncate(ticks), .dwHighDateTime = @intCast(ticks >> 32) };
    var utc: c.SYSTEMTIME = undefined;
    var t: c.SYSTEMTIME = undefined;
    _ = c.FileTimeToSystemTime(&ft, &utc);
    _ = c.SystemTimeToTzSpecificLocalTime(null, &utc, &t);
    const months = [_][]const u8{ "Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec" };
    const hour = if (t.wHour % 12 == 0) 12 else t.wHour % 12;
    return std.fmt.allocPrint(a, "{s} {d}, {d}:{d:0>2} {s}", .{ months[@max(1, @min(12, t.wMonth)) - 1], t.wDay, hour, t.wMinute, if (t.wHour < 12) "AM" else "PM" });
}

// ---------------------------------------------------------------- Windows

var app: App = undefined;
var ready = false;

fn news() void {
    _ = c.PostMessageW(app.hwnd, WM_NEWS, 0, 0);
}

fn place(l: c.LPARAM) void {
    const v: u32 = @truncate(@as(u64, @bitCast(l)));
    app.mx = @as(f32, @floatFromInt(@as(i16, @bitCast(@as(u16, @truncate(v)))))) / app.scale;
    app.my = @as(f32, @floatFromInt(@as(i16, @bitCast(@as(u16, @truncate(v >> 16)))))) / app.scale;
}

fn onMessage(hwnd: c.HWND, msg: c.UINT, wp: c.WPARAM, lp: c.LPARAM) callconv(.winapi) c.LRESULT {
    if (!ready) return c.DefWindowProcW(hwnd, msg, wp, lp);
    return handle(hwnd, msg, wp, lp) catch |e| {
        app.failed(e);
        return 0;
    };
}

fn handle(hwnd: c.HWND, msg: c.UINT, wp: c.WPARAM, lp: c.LPARAM) !c.LRESULT {
    const x = &app;
    switch (msg) {
        c.WM_PAINT => {
            var ps: c.PAINTSTRUCT = undefined;
            _ = c.BeginPaint(hwnd, &ps);
            defer _ = c.EndPaint(hwnd, &ps);
            x.paint() catch |e| {
                std.log.err("paint: {s}", .{@errorName(e)});
                x.dropTarget();
            };
        },
        c.WM_ERASEBKGND => return 1,
        c.WM_SIZE => {
            if (x.rt) |rt| {
                const s = c.D2D1_SIZE_U{ .width = @intCast(@max(1, lp & 0xFFFF)), .height = @intCast(@max(1, (lp >> 16) & 0xFFFF)) };
                if (rt.lpVtbl.*.Resize.?(rt, &s) < 0) x.dropTarget();
            }
            x.repaint();
        },
        c.WM_DPICHANGED => {
            const r: *const c.RECT = @ptrFromInt(@as(usize, @bitCast(lp)));
            x.dropTarget();
            _ = c.SetWindowPos(hwnd, null, r.left, r.top, r.right - r.left, r.bottom - r.top, c.SWP_NOZORDER | c.SWP_NOACTIVATE);
        },
        c.WM_GETMINMAXINFO => {
            const m: *c.MINMAXINFO = @ptrFromInt(@as(usize, @bitCast(lp)));
            m.ptMinTrackSize = .{ .x = @intFromFloat(720 * x.scale), .y = @intFromFloat(560 * x.scale) };
        },
        c.WM_LBUTTONDOWN, c.WM_LBUTTONDBLCLK => {
            place(lp);
            try x.mouseDown(msg == c.WM_LBUTTONDBLCLK);
        },
        c.WM_LBUTTONUP => {
            place(lp);
            try x.mouseUp();
        },
        c.WM_MOUSEMOVE => {
            place(lp);
            try x.mouseMove();
            var track = c.TRACKMOUSEEVENT{ .cbSize = @sizeOf(c.TRACKMOUSEEVENT), .dwFlags = c.TME_LEAVE, .hwndTrack = hwnd, .dwHoverTime = 0 };
            _ = c.TrackMouseEvent(&track);
        },
        c.WM_MOUSELEAVE => if (c.GetCapture() != hwnd) {
            x.mx = -1;
            x.my = -1;
            x.repaint();
        },
        c.WM_MOUSEWHEEL, w.WM_MOUSEHWHEEL => {
            const delta: i16 = @bitCast(@as(u16, @truncate(wp >> 16)));
            const at: u32 = @truncate(@as(u64, @bitCast(lp)));
            var p = c.POINT{ .x = @as(i16, @bitCast(@as(u16, @truncate(at)))), .y = @as(i16, @bitCast(@as(u16, @truncate(at >> 16)))) };
            _ = c.ScreenToClient(hwnd, &p);
            x.mx = @as(f32, @floatFromInt(p.x)) / x.scale;
            x.my = @as(f32, @floatFromInt(p.y)) / x.scale;
            const by = @as(f32, @floatFromInt(delta)) * 0.8;
            const across = msg == w.WM_MOUSEHWHEEL;
            x.wheel(if (across) -by else by, wp & c.MK_CONTROL != 0, across or wp & c.MK_SHIFT != 0);
        },
        c.WM_SETCURSOR => {
            if (lp & 0xFFFF != c.HTCLIENT) return c.DefWindowProcW(hwnd, msg, wp, lp);
            const z = x.find(x.mx, x.my);
            const id: usize = if (z) |q| switch (q.action) {
                .none, .cancel => 32512, // Arrow
                .field => 32513, // Text
                .grab_text => 32646, // Move
                else => 32649, // Hand
            } else if (x.doc) |d| for (d.leaves.items) |l| {
                if (l.box.has(x.mx, x.my)) break 32513;
            } else 32512 else 32512;
            _ = w.SetCursor(w.LoadCursorW(null, id));
            return 1;
        },
        c.WM_CHAR => try x.char(@truncate(wp)),
        c.WM_KEYDOWN => try x.key(wp),
        c.WM_TIMER => x.timer(wp),
        WM_NEWS => {
            x.work.lock.lock();
            const in = x.work.email.len > 0 and x.work.state != .failed;
            const asked = x.work.asked;
            x.work.lock.unlock();
            if (x.dialog == .account and in and !asked and x.focus != null) x.hideDialog();
            x.repaint();
        },
        c.WM_ACTIVATE => {
            if (wp & 0xFFFF == 0) x.saveTyping() else x.work.add(.sync);
            x.repaint();
        },
        c.WM_QUERYENDSESSION => {
            x.saveTyping();
            return 1;
        },
        c.WM_CLOSE => x.close(),
        c.WM_DESTROY => c.PostQuitMessage(0),
        else => return c.DefWindowProcW(hwnd, msg, wp, lp),
    }
    return 0;
}

/// Next to the program, so that the notes are where the program is and not on a full drive C. Where that is not allowed,
/// for example in Program Files, in the folder that Windows has for this. LINEN_DATA names another one.
fn openData(a: Allocator) !std.fs.Dir {
    if (std.process.getEnvVarOwned(a, "LINEN_DATA") catch null) |p| return std.fs.cwd().makeOpenPath(p, .{});
    const beside = try std.fs.path.join(a, &.{ try std.fs.selfExeDirPathAlloc(a), "Linen Anime Data" });
    if (std.fs.cwd().makeOpenPath(beside, .{})) |d| {
        var dir = d;
        if (dir.writeFile(.{ .sub_path = ".writable", .data = "" })) {
            dir.deleteFile(".writable") catch {};
            return dir;
        } else |_| dir.close();
    } else |_| {}
    return std.fs.cwd().makeOpenPath(try std.fs.path.join(a, &.{ try std.process.getEnvVarOwned(a, "LOCALAPPDATA"), "Linen Anime" }), .{});
}

pub fn main() void {
    run() catch |e| {
        var buf: [200]u8 = undefined;
        const words = std.fmt.bufPrintZ(&buf, "Linen Anime could not start ({s}).", .{@errorName(e)}) catch return;
        _ = c.MessageBoxA(null, words.ptr, "Linen Anime", c.MB_OK | c.MB_ICONERROR);
    };
}

fn run() !void {
    const class = w.L("LinenAnimeWindow").ptr;
    if (!std.process.hasEnvVarConstant("LINEN_DATA")) {
        // Two of them would write over each other's notes
        _ = c.CreateMutexW(null, 0, w.L("LinenAnimeIsOpen").ptr);
        if (c.GetLastError() == c.ERROR_ALREADY_EXISTS) {
            const other = c.FindWindowW(class, null);
            if (other != null) {
                _ = c.ShowWindow(other, if (c.IsIconic(other) != 0) c.SW_RESTORE else c.SW_SHOW);
                _ = c.SetForegroundWindow(other);
            }
            return;
        }
    }
    _ = c.CoInitializeEx(null, c.COINIT_APARTMENTTHREADED);
    const root = try openData(gpa);
    app = .{
        .g = try .init(gpa),
        .root = root,
        .store = try .init(gpa, root),
        .work = undefined,
        .frame = .init(gpa),
        .lib = .init(gpa),
        .fields = .{ try .init(gpa, ""), try .init(gpa, ""), try .init(gpa, "") },
    };
    if (root.readFileAlloc(gpa, "settings.json", 1 << 16)) |text| {
        app.set = std.json.parseFromSliceLeaky(Settings, gpa, text, .{ .ignore_unknown_fields = true }) catch .{};
    } else |_| {}
    app.work = .{ .gpa = gpa, .store = &app.store, .root = root, .client = undefined, .notify = &news };
    try app.work.open();

    const instance = c.GetModuleHandleW(null);
    var wc = std.mem.zeroes(c.WNDCLASSEXW);
    wc.cbSize = @sizeOf(c.WNDCLASSEXW);
    wc.style = c.CS_DBLCLKS;
    wc.lpfnWndProc = &onMessage;
    wc.hInstance = instance;
    
    wc.lpszClassName = class;
    if (c.RegisterClassExW(&wc) == 0) return error.WindowsRefused;
    app.hwnd = c.CreateWindowExW(0, class, w.L("Linen Anime").ptr, c.WS_OVERLAPPEDWINDOW, c.CW_USEDEFAULT, c.CW_USEDEFAULT, app.set.width, app.set.height, null, null, instance, null) orelse return error.WindowsRefused;
    for ([_]c.WPARAM{ c.ICON_BIG, c.ICON_SMALL }, [_]c_int{ c.SM_CXICON, c.SM_CXSMICON }) |kind, metric| {
        const px = c.GetSystemMetrics(metric);
        _ = c.SendMessageW(app.hwnd, c.WM_SETICON, kind, @bitCast(w.LoadImageW(instance, 2, c.IMAGE_ICON, px, px, c.LR_SHARED)));
    }
    // Where it was last time, as far as that monitor is still there, and never larger than the screen
    if (app.set.x) |left| if (app.set.y) |top| {
        _ = c.SetWindowPos(app.hwnd, null, left, top, 0, 0, c.SWP_NOSIZE | c.SWP_NOZORDER | c.SWP_NOACTIVATE);
    };
    var info = std.mem.zeroes(c.MONITORINFO);
    info.cbSize = @sizeOf(c.MONITORINFO);
    _ = c.GetMonitorInfoW(c.MonitorFromWindow(app.hwnd, c.MONITOR_DEFAULTTONEAREST), &info);
    const screen = info.rcWork;
    const dpi: i32 = @intCast(c.GetDpiForWindow(app.hwnd));
    app.scale = @as(f32, @floatFromInt(dpi)) / 96;
    const width = @min(@divTrunc(std.math.clamp(app.set.width, 720, 8000) * dpi, 96), screen.right - screen.left);
    const height = @min(@divTrunc(std.math.clamp(app.set.height, 560, 8000) * dpi, 96), screen.bottom - screen.top);
    const left = std.math.clamp(app.set.x orelse screen.left + @divTrunc(screen.right - screen.left - width, 2), screen.left, screen.right - width);
    const top = std.math.clamp(app.set.y orelse screen.top + @divTrunc(screen.bottom - screen.top - height, 2), screen.top, screen.bottom - height);
    _ = c.SetWindowPos(app.hwnd, null, left, top, width, height, c.SWP_NOZORDER | c.SWP_NOACTIVATE);
    ready = true;
    app.darkFrame();
    _ = c.ShowWindow(app.hwnd, if (app.set.maximized) c.SW_SHOWMAXIMIZED else c.SW_SHOWNORMAL);
    try app.work.start();
    app.work.add(.sync);
    _ = c.SetTimer(app.hwnd, timer_sync, 60_000, null);
    _ = c.SetTimer(app.hwnd, timer_blink, 530, null);

    var msg: c.MSG = undefined;
    while (c.GetMessageW(&msg, null, 0, 0) > 0) {
        _ = c.TranslateMessage(&msg);
        _ = c.DispatchMessageW(&msg);
    }
}
