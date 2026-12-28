const std = @import("std");

pub fn build(b: *std.Build) void {
    const target = b.standardTargetOptions(.{ .default_target = .{ .cpu_arch = .x86_64, .os_tag = .windows, .abi = .gnu } });
    const optimize = b.standardOptimizeOption(.{ .preferred_optimize_mode = .ReleaseSafe });

    const app = b.addExecutable(.{ .name = "Linen Anime", .root_module = module(b, "src/main.zig", target, optimize) });
    app.subsystem = .Windows;
    app.addWin32ResourceFile(.{ .file = b.path("res/app.rc") });
    b.installArtifact(app);

    const synctest = b.addExecutable(.{ .name = "synctest", .root_module = module(b, "src/synctest.zig", target, .Debug) });
    b.step("synctest", "Build the sync test, which needs the Firebase emulators").dependOn(&b.addInstallArtifact(synctest, .{}).step);

    const tests = b.addTest(.{ .root_module = module(b, "src/tests.zig", target, .Debug) });
    b.step("test", "Run the unit tests").dependOn(&b.addRunArtifact(tests).step);
}

fn module(b: *std.Build, root: []const u8, target: std.Build.ResolvedTarget, optimize: std.builtin.OptimizeMode) *std.Build.Module {
    const m = b.createModule(.{ .root_source_file = b.path(root), .target = target, .optimize = optimize, .link_libc = true });
    for ([_][]const u8{ "user32", "gdi32", "d2d1", "dwrite", "ole32", "windowscodecs", "winhttp", "crypt32", "shell32", "imm32", "shlwapi", "dwmapi", "ws2_32", "uuid" }) |lib| m.linkSystemLibrary(lib, .{});
    // The Android app next door has the fonts and the address of the cloud
    m.addAnonymousImport("google-services.json", .{ .root_source_file = b.path("../app/google-services.json") });
    for ([_][]const u8{
        "bricolage_grotesque_bold", "bricolage_grotesque_extrabold", "caveat_medium",      "dancing_script", "dm_sans",
        "inter_medium",             "inter_bold",                    "jetbrains_mono_medium", "jetbrains_mono_bold", "kalam_regular",
        "kalam_bold",               "noto_serif_regular",            "noto_serif_bold",    "patrick_hand",
    }) |f| m.addAnonymousImport(b.fmt("{s}.ttf", .{f}), .{ .root_source_file = b.path(b.fmt("../app/src/main/res/font/{s}.ttf", .{f})) });
    return m;
}
