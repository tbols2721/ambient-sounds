#!/usr/bin/env python3
"""ADB black-box smoke for an isolated, freshly provisioned Android emulator only."""
import argparse, pathlib, re, subprocess, time, xml.etree.ElementTree as ET
UI_PATH = "/data/local/tmp/ambient-smoke-ui.xml"
P = "io.github.tbols2721.ambientsounds"
def adb(*args, check=True):
    return subprocess.run(["adb","-s",SERIAL,*args], check=check, text=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=20).stdout
def screenshot(name):
    if not CAPTURE:return
    CAPTURE.mkdir(parents=True,exist_ok=True)
    image=subprocess.run(["adb","-s",SERIAL,"exec-out","screencap","-p"],check=True,capture_output=True,timeout=20).stdout
    assert image.startswith(b"\x89PNG\r\n\x1a\n")
    (CAPTURE/(name+".png")).write_bytes(image)
def xml():
    adb("shell","rm","-f",UI_PATH)
    result=adb("shell","uiautomator","dump",UI_PATH)
    if "dumped to:" not in result: raise RuntimeError("UI dump not ready: "+result.strip()[:180])
    return ET.fromstring(adb("shell","cat",UI_PATH))
def wait_text(text,seconds=35):
    end=time.monotonic()+seconds
    last="no valid UI tree"; seen=[]
    while time.monotonic()<end:
        try:
            nodes=list(xml().iter("node"))
            seen=[n.get("text") or n.get("content-desc") for n in nodes if n.get("text") or n.get("content-desc")]
            for node in nodes:
                if any((node.get(k) or "").casefold()==text.casefold() for k in ("text","content-desc")):return node
        except (RuntimeError, ET.ParseError, subprocess.SubprocessError) as ex:
            last=str(ex)[:240]
        time.sleep(.4)
    raise AssertionError("Missing UI element: "+text+"; labels="+str(seen[:20])+"; dump="+last)
def tap_node(node):
    x1,y1,x2,y2=map(int,re.findall(r"\d+",node.get("bounds","")))
    adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))
def tap(text):
    tap_node(wait_text(text))
def swipe_scroll(down):
    tree=xml()
    scroll=next(n for n in tree.iter("node") if n.get("class")=="android.widget.ScrollView")
    x1,y1,x2,y2=map(int,re.findall(r"\d+",scroll.get("bounds","")))
    x=(x1+x2)//2
    low=y1+(y2-y1)*3//4;high=y1+(y2-y1)//4
    start,end=(low,high) if down else (high,low)
    adb("shell","input","swipe",str(x),str(start),str(x),str(end),"350")
    time.sleep(.4)
def choose_timer():
    for _ in range(4):
        spinner=next((n for n in xml().iter("node") if n.get("class")=="android.widget.Spinner" and n.get("content-desc")=="Sleep timer"),None)
        if spinner is not None:
            tap_node(spinner);tap("15 minutes")
            for _ in range(4):
                if any((n.get("text") or "").casefold()=="stop" for n in xml().iter("node")):break
                swipe_scroll(False)
            break
        swipe_scroll(True)
    else:raise AssertionError("Sleep timer spinner not visible")
    wait_text("Stop")
    end=time.monotonic()+25
    while time.monotonic()<end:
        labels=[n.get("text","") for n in xml().iter("node")]
        if any(re.fullmatch(r"Stops in (?:14:[0-5]\d|15:00)",label) for label in labels):return
        time.sleep(.5)
    raise AssertionError("Active 15-minute timer countdown not visible")
def fg():
    text=adb("shell","dumpsys","activity","services",P)
    return "isForeground=true" in text or "foregroundId=1001" in text
def wait_fg(expected,seconds=20):
    end=time.monotonic()+seconds
    while time.monotonic()<end:
        if fg()==expected:return
        time.sleep(.25)
    raise AssertionError("Foreground playback mismatch")
def launch():
    adb("shell","am","start","-W","-n",P+"/.MainActivity")
if __name__=="__main__":
    q=argparse.ArgumentParser();q.add_argument("--serial",required=True);q.add_argument("--apk",required=True);q.add_argument("--previous-apk");q.add_argument("--screenshots",type=pathlib.Path);a=q.parse_args()
    CAPTURE=a.screenshots
    SERIAL=a.serial
    if not re.fullmatch(r"emulator-\d+",SERIAL):raise SystemExit("Only an isolated emulator serial is permitted")
    if adb("shell","getprop","ro.kernel.qemu").strip()!="1":raise SystemExit("Not an emulator")
    adb("shell","input","keyevent","KEYCODE_WAKEUP")
    adb("shell","wm","dismiss-keyguard")
    if a.previous_apk:
        adb("install",a.previous_apk)
        launch();wait_text("Play")
        tap("Train interior")
        assert wait_text("Train interior").get("checked")=="true"
        adb("shell","am","force-stop",P)
        wait_fg(False)
    adb("install","-r",a.apk)
    adb("shell","input","keyevent","KEYCODE_WAKEUP")
    adb("shell","wm","dismiss-keyguard")
    launch();wait_text("Play")
    screenshot("01-ready")
    if a.previous_apk:
        assert wait_text("Train interior").get("checked")=="true","Previous signed app settings lost on upgrade"
    tap("Train interior")
    tap("Play");wait_text("Playing");wait_text("Stop");wait_fg(True)
    screenshot("02-playing")
    choose_timer()
    screenshot("03-timer")
    assert "Train interior" in adb("shell","dumpsys","media_session"),"Media session title not published"
    adb("shell","input","keyevent","KEYCODE_HOME")
    time.sleep(3);wait_fg(True)
    adb("shell","input","keyevent","KEYCODE_SLEEP");time.sleep(5);wait_fg(True)
    adb("shell","input","keyevent","KEYCODE_WAKEUP")
    adb("shell","wm","dismiss-keyguard");launch();wait_text("Stop")
    tap("Stop");wait_text("Play");wait_fg(False)
    screenshot("04-stopped")
    assert not any((n.get("text") or "").startswith("Stops in ") for n in xml().iter("node")),"Stop did not clear timer"
    adb("shell","am","force-stop",P);time.sleep(1);wait_fg(False)
    launch();wait_text("Play")
    train=wait_text("Train interior");assert train.get("checked")=="true","Sound setting not retained"
    assert not fg(),"Unexpected restart"
    tap("Play");wait_text("Playing");wait_text("Stop");wait_fg(True)
    adb("shell","am","force-stop",P);wait_fg(False)
    adb("shell","rm","-f",UI_PATH)
    print("Isolated Android launch, selection, foreground playback, screen-off, resume, Stop, settings, and force-stop passed")
