package com.palash.flagship

enum class Confidence(val label: String) {
    SOLID("Standard Android setting"),
    LIKELY("Likely works"),
    EXPERIMENTAL("Experimental: ROM may reject it")
}

data class Toggle(
    val id: String,
    val title: String,
    val desc: String,
    val confidence: Confidence,
    val on: List<String>,
    val off: List<String>,
    val probe: String,      // command whose output tells us if the toggle is active
    val onValue: String,    // output of probe when active
    val custom: Boolean = false
)

object Toggles {
    val builtIn = listOf(
        Toggle(
            "blur_window", "Window blur (system-wide)",
            "Makes sure Android's window-level blur is not disabled. Needed for blurred panels and open/close blur where the ROM supports it.",
            Confidence.SOLID,
            on = listOf("settings put global disable_window_blurs 0"),
            off = listOf("settings delete global disable_window_blurs"),
            probe = "settings get global disable_window_blurs", onValue = "0"
        ),
        Toggle(
            "anim_snappy", "Snappier animations (0.7x)",
            "Scales window, transition and animator durations to 0.7x for a faster, flagship feel.",
            Confidence.SOLID,
            on = listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale")
                .map { "settings put global $it 0.7" },
            off = listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale")
                .map { "settings put global $it 1.0" },
            probe = "settings get global window_animation_scale", onValue = "0.7"
        ),
        Toggle(
            "refresh_peak", "Peak refresh rate 120 Hz",
            "Asks the system to allow up to 120 Hz. ColorOS also has per-app rules, so some apps may still be capped.",
            Confidence.LIKELY,
            on = listOf("settings put system peak_refresh_rate 120.0"),
            off = listOf("settings delete system peak_refresh_rate"),
            probe = "settings get system peak_refresh_rate", onValue = "120.0"
        ),
        Toggle(
            "refresh_min", "Lock minimum refresh 120 Hz",
            "Keeps the panel at 120 Hz always. Smoother, but uses noticeably more battery.",
            Confidence.EXPERIMENTAL,
            on = listOf("settings put system min_refresh_rate 120.0"),
            off = listOf("settings delete system min_refresh_rate"),
            probe = "settings get system min_refresh_rate", onValue = "120.0"
        ),
        Toggle(
            "freeform", "Freeform / resizable windows",
            "Enables freeform window support and forces apps to be resizable (multi-window power-user feature).",
            Confidence.LIKELY,
            on = listOf("settings put global enable_freeform_support 1", "settings put global force_resizable_activities 1"),
            off = listOf("settings put global enable_freeform_support 0", "settings put global force_resizable_activities 0"),
            probe = "settings get global enable_freeform_support", onValue = "1"
        ),
        Toggle(
            "oplus_anim_level", "OPlus animation level 2",
            "Sets persist.sys.oplus.anim_level=2, the value used by community blur/animation modules. Non-root adb often cannot set persist.* props; the app will tell you if it was rejected.",
            Confidence.EXPERIMENTAL,
            on = listOf("setprop persist.sys.oplus.anim_level 2"),
            off = listOf("setprop persist.sys.oplus.anim_level ''"),
            probe = "getprop persist.sys.oplus.anim_level", onValue = "2"
        ),
        Toggle(
            "oplus_upgrade_anim", "OPlus upgrade animation level 2",
            "Sets persist.sys.oplus.upgrade_anim_level=2 (listed in community ColorOS 16 blur/animation modules). May need a SystemUI restart or reboot to show.",
            Confidence.EXPERIMENTAL,
            on = listOf("setprop persist.sys.oplus.upgrade_anim_level 2"),
            off = listOf("setprop persist.sys.oplus.upgrade_anim_level 0"),
            probe = "getprop persist.sys.oplus.upgrade_anim_level", onValue = "2"
        ),
        Toggle(
            "wallpaper_anim", "Wallpaper animation",
            "Sets persist.sys.wallpaperanimation.enable=true (wallpaper zoom/parallax effects in community modules).",
            Confidence.EXPERIMENTAL,
            on = listOf("setprop persist.sys.wallpaperanimation.enable true"),
            off = listOf("setprop persist.sys.wallpaperanimation.enable false"),
            probe = "getprop persist.sys.wallpaperanimation.enable", onValue = "true"
        ),
        Toggle(
            "oplus_dyn_blur", "SystemUI dynamic blur",
            "Sets persist.sys.oplus.systemui.dynamic_blur=true (notification shade / recents blur in community modules). Same caveat as above.",
            Confidence.EXPERIMENTAL,
            on = listOf("setprop persist.sys.oplus.systemui.dynamic_blur true"),
            off = listOf("setprop persist.sys.oplus.systemui.dynamic_blur ''"),
            probe = "getprop persist.sys.oplus.systemui.dynamic_blur", onValue = "true"
        )
    )
}
