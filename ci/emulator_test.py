"""Install the APK on an emulator, click through it and keep screenshots and logs."""
import os
import re
import subprocess
import time

os.makedirs("shots", exist_ok=True)


def adb(*args):
    return subprocess.run(["adb", *args], capture_output=True).stdout


def shell(cmd):
    return adb("shell", cmd).decode(errors="replace")


def shot(name):
    time.sleep(3)
    with open(f"shots/{name}.png", "wb") as f:
        f.write(adb("exec-out", "screencap", "-p"))
    shell("uiautomator dump /sdcard/ui.xml")
    with open(f"shots/{name}.xml", "w") as f:
        f.write(shell("cat /sdcard/ui.xml"))


def tap_text(*texts):
    shell("uiautomator dump /sdcard/ui.xml")
    xml = shell("cat /sdcard/ui.xml")
    for text in texts:
        for node in re.findall(r"<node [^>]*>", xml):
            if f'text="{text}"' in node:
                x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node).groups())
                shell(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")
                time.sleep(2)
                return True
    print("not found:", texts)
    return False


def open_app():
    shell("am start -W -n com.gameglow/.MainActivity")
    time.sleep(3)


def open_target():
    shell("settings put system user_rotation 0")
    shell("am start -a android.intent.action.VIEW -d https://en.wikipedia.org/wiki/Parrot com.android.chrome")
    time.sleep(8)


# The fresh emulator's launcher can stall; keep its error dialog off the screen.
shell("settings put global hide_error_dialogs 1")
shell("am force-stop com.google.android.apps.nexuslauncher")
time.sleep(20)
adb("install", "-g", "app/build/outputs/apk/debug/app-debug.apk")
shell("appops set com.gameglow SYSTEM_ALERT_WINDOW allow")
shell("echo 'chrome --disable-fre --no-first-run' > /data/local/tmp/chrome-command-line")
shell("am set-debug-app --persistent com.android.chrome")
open_target()
tap_text("No thanks", "Got it")
open_target()
tap_text("No thanks", "Got it")
open_app()
shot("1-home")

def tap(x, y):
    shell(f"input tap {x} {y}")
    time.sleep(2)


def scroll(times):
    for _ in range(times):
        shell("input swipe 540 1900 540 600 300")
        time.sleep(1)


tap_text("Start Lite mode")
open_target()
shot("2-lite-bubble")
tap(63, 510)
shot("3-lite-panel")
shell("input keyevent BACK")
tap(63, 510)
shot("4-lite-effect")
scroll(2)       # touches must pass through the overlay
shot("5-lite-scrolled")

shell("am force-stop com.gameglow")
open_target()
open_app()
tap_text("Start Enhance mode")
shot("6-consent")
# Android 15 dialog: keep "A single app", then pick Chrome from the list.
tap_text("Next", "Start", "Start now")
tap_text("Chrome")
time.sleep(3)
tap(63, 510)
shot("7-enhance-panel")
tap(223, 942)    # Before / After on
tap(775, 1224)   # Ultra Perf (33%)
tap(357, 837)    # Close
shot("8-fsr-33")
tap(63, 510)
tap(223, 1329)   # FSR off
tap(357, 837)
shot("9-bilinear-33")
tap(63, 510)
tap(223, 942)    # Before / After off
tap(775, 711)    # Pixel preset
tap(357, 837)
shot("10-pixel")
tap(63, 510)
tap(537, 711)    # Real* preset
tap(357, 837)
shot("11-real")
shell("settings put system accelerometer_rotation 0")
shell("settings put system user_rotation 1")
time.sleep(5)
shot("12-landscape")

with open("shots/log.txt", "wb") as f:
    f.write(adb("logcat", "-d", "-s", "GameGlow:*", "AndroidRuntime:E"))
