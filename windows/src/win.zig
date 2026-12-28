//! The parts of Windows this app uses, from the headers that come with Zig.
pub const c = @cImport({
    @cDefine("COBJMACROS", "1");
    @cDefine("UNICODE", "1");
    @cDefine("_UNICODE", "1");
    @cDefine("_WIN32_WINNT", "0x0A00");
    @cDefine("WIN32_LEAN_AND_MEAN", "1");
    @cInclude("winsock2.h");
    @cInclude("windows.h");
    @cInclude("windowsx.h");
    @cInclude("d2d1.h");
    @cInclude("dwrite_3.h");
    @cInclude("wincodec.h");
    @cInclude("winhttp.h");
    @cInclude("dpapi.h");
    @cInclude("shellapi.h");
    @cInclude("imm.h");
});

pub extern "shlwapi" fn SHCreateMemStream(init: ?[*]const u8, len: c.UINT) callconv(.winapi) ?*c.IStream;
pub extern "dwmapi" fn DwmSetWindowAttribute(hwnd: c.HWND, attr: c.DWORD, value: *const anyopaque, size: c.DWORD) callconv(.winapi) c.HRESULT;

pub inline fn L(comptime s: []const u8) [:0]const u16 {
    return comptime blk: {
        @setEvalBranchQuota(20000);
        break :blk @import("std").unicode.utf8ToUtf16LeStringLiteral(s);
    };
}

pub fn check(hr: c.HRESULT) !void {
    if (hr < 0) return error.WindowsRefused;
}

// The headers have these with pointers in place of numbers, and Zig wants pointers to be even
pub extern "user32" fn LoadImageW(instance: ?*anyopaque, id: usize, kind: c.UINT, cx: i32, cy: i32, flags: c.UINT) callconv(.winapi) usize;
pub extern "user32" fn LoadCursorW(instance: ?*anyopaque, id: usize) callconv(.winapi) usize;
pub extern "user32" fn SetCursor(cursor: usize) callconv(.winapi) usize;
pub const WM_MOUSEHWHEEL = 0x020E;
