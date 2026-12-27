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
    shell("am start -a android.intent.action.VIEW -d https://en.wikipedia.org/wiki/Parrot com.android.chrome")
    time.sleep(8)


adb("install", "-g", "app/build/outputs/apk/debug/app-debug.apk")
shell("appops set com.gameglow SYSTEM_ALERT_WINDOW allow")
shell("echo 'chrome --disable-fre --no-first-run' > /data/local/tmp/chrome-command-line")
shell("am set-debug-app --persistent com.android.chrome")
open_target()
tap_text("No thanks", "Got it")
open_app()
shot("1-home")

tap_text("Start Lite mode")
open_target()
shot("2-lite-bubble")
shell("input tap 63 510")
shot("3-lite-panel")
tap_text("Cinema")
tap_text("Close panel")
shot("4-lite-effect")

shell("am force-stop com.gameglow")
open_target()
open_app()
tap_text("Start Enhance mode")
shot("5-consent")
# Android 15 dialog: keep "A single app", then pick Chrome from the list.
tap_text("Next", "Start", "Start now")
shot("6-picker")
tap_text("Chrome")
shot("7-enhance-bubble")
shell("input tap 63 510")
shot("8-enhance-panel")
tap_text("Vivid")
tap_text("Before / After (kaliwa = original)")
tap_text("Close panel")
shot("9-enhance-effect")

with open("shots/log.txt", "wb") as f:
    f.write(adb("logcat", "-d", "-s", "GameGlow:*", "AndroidRuntime:E"))
