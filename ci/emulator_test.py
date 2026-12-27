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
tap(63, 510)
shot("2-lite-panel")
shell("am force-stop com.gameglow")

open_target()
open_app()
tap_text("Start Enhance mode")
tap_text("Next", "Start", "Start now")
tap_text("Chrome")
time.sleep(3)
shot("3-enhance-native")
tap(63, 510)
shot("4-enhance-panel")
tap(223, 942)    # Before / After on
tap(360, 836)    # Close
shot("4a-native-split")
tap(63, 510)
tap(774, 1226)   # Ultra Perf (50% output)
tap(360, 836)
shot("4b-ultra-perf")
# keep the captured app moving while the meter counts
moving = subprocess.Popen(["adb", "shell", "for i in 1 2 3 4 5 6 7 8 9 10 11 12; do "
                           "input swipe 540 1800 540 700 600; input swipe 540 700 540 1800 600; done"])
time.sleep(5)
with open("shots/4c-fps-moving.png", "wb") as f:
    f.write(adb("exec-out", "screencap", "-p"))
moving.wait()
shell("am force-stop com.gameglow")
open_app()
scroll(3)
shot("5-performance-card")
tap_text("Pumili ng laro")
shot("6-game-list")

with open("shots/log.txt", "wb") as f:
    f.write(adb("logcat", "-d", "-s", "GameGlow:*", "AndroidRuntime:E"))
