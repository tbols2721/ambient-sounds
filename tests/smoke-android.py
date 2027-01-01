#!/usr/bin/env python3
"""ADB black-box smoke for an isolated, freshly provisioned Android emulator only."""
import argparse, json, pathlib, re, struct, subprocess, time, xml.etree.ElementTree as ET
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
def wait_text(text,seconds=35,widget=None):
    end=time.monotonic()+seconds
    last="no valid UI tree"; seen=[]
    while time.monotonic()<end:
        try:
            nodes=list(xml().iter("node"))
            seen=[n.get("text") or n.get("content-desc") for n in nodes if n.get("text") or n.get("content-desc")]
            for node in nodes:
                if widget is not None and node.get("class")!=widget:continue
                if any((node.get(k) or "").casefold()==text.casefold() for k in ("text","content-desc")):return node
                # Catalog RadioButton adds a second descriptive source line;
                # match its exact first display line only, never a substring.
                if widget=="android.widget.RadioButton" and (node.get("text") or "").split("\n",1)[0].casefold()==text.casefold():return node
        except (RuntimeError, ET.ParseError, subprocess.SubprocessError) as ex:
            last=str(ex)[:240]
        time.sleep(.4)
    raise AssertionError("Missing UI element: "+text+"; labels="+str(seen[:20])+"; dump="+last)
def tap_node(node):
    x1,y1,x2,y2=map(int,re.findall(r"\d+",node.get("bounds","")))
    adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2))
def tap(text):
    tap_node(wait_text(text))
def sound(text):return wait_text(text,widget="android.widget.RadioButton")
def category_for(text):
    if text in ("Aircraft cabin","737 cabin","A320 cabin"):return "Aircraft"
    if text in ("Train interior","Deep rail","Smooth rail"):return "Train"
    if text in ("White noise","Pink noise","Brown noise"):return "Noise"
    raise AssertionError("Unexpected sound label: "+text)
def open_library(category):
    node=wait_text(category,widget="android.widget.Button");check_hit(node);tap_node(node)
    wait_text(category+" sounds")
def assert_selected_sound(text):
    wait_text(text,widget="android.widget.TextView")
    open_library(category_for(text))
    assert sound(text).get("checked")=="true","Sound selection did not become checked"
    tap("Close")
def select_sound(text):
    open_library(category_for(text))
    node=sound(text);check_hit(node)
    detail={"737 cabin":"Recorded · 3m 30s loop","A320 cabin":"Recorded · 4m loop"}.get(text,"Generated · continuous")
    assert node.get("content-desc")==text+", "+detail,"Catalog provenance not exposed in native accessible selection"
    tap_node(node)
    assert_selected_sound(text)
def select_prior_sound():
    # The immutable v0.1.0 uses a direct radio list. Scope historical geometry
    # strictly to the installed predecessor version, not a guessed UI label.
    package=adb("shell","dumpsys","package",P)
    legacy=bool(re.search(r"(?m)^\s*versionName=0\.1\.0\s*$",package) and
                re.search(r"(?m)^\s*versionCode=1(?:\s|$)",package))
    if legacy:
        tap_node(sound("Train interior"));assert sound("Train interior").get("checked")=="true"
    else:
        select_sound("Deep rail")
    return legacy
def screen_size():
    image=subprocess.run(["adb","-s",SERIAL,"exec-out","screencap","-p"],check=True,capture_output=True,timeout=20).stdout
    assert image.startswith(b"\x89PNG\r\n\x1a\n")
    return struct.unpack(">II",image[16:24])
def rotate(landscape):
    adb("shell","settings","put","system","accelerometer_rotation","0")
    adb("shell","settings","put","system","user_rotation","1" if landscape else "0")
    for _ in range(20):
        w,h=screen_size()
        if (w>h)==landscape:return
        time.sleep(.5)
    raise AssertionError("Emulator orientation did not change")
def hit_bounds(node):
    density=adb("shell","wm","density")
    values=re.findall(r"(?:Physical|Override) density: (\d+)",density)
    scale=int(values[-1])/160
    x1,y1,x2,y2=map(int,re.findall(r"\d+",node.get("bounds","")))
    return (x2-x1)/scale,(y2-y1)/scale
def check_hit(node):
    w,h=hit_bounds(node)
    assert w>=47 and h>=47,f"Visible hit target smaller than 48dp: {w:.1f}×{h:.1f}dp {node.get('content-desc') or node.get('text')}"
def ensure_control(label,widget):
    for _ in range(4):
        try:
            node=wait_text(label,seconds=3,widget=widget)
            # The app uses edge-to-edge; a complete accessibility node can
            # still sit behind the system navigation bar. Scroll into the
            # inner viewport before tapping rather than sending Home.
            x1,y1,x2,y2=map(int,re.findall(r"\d+",node.get("bounds","")))
            _,height=screen_size()
            if min(hit_bounds(node))>=47 and y2<=height*0.9:return node
        except AssertionError:pass
        swipe_scroll(True)
    raise AssertionError("Full 48dp control not reachable: "+label)
def legacy_level_control(label):
    # The already-published v0.1.0 uses a tall vertical ScrollView containing
    # full-width sliders. A large center swipe can overshoot a slider or start
    # on it. Walk short vertical steps in its empty outer padding instead.
    # The actual immutable signed 0.1.0 SeekBar accessibility node is 17.9dp
    # high even when fully visible (diagnostic run 53162437010). Test real
    # old input with >=16dp height and >=48dp width, not the new accessibility
    # standard. Do not apply this path to any later app or relax new checks.
    for attempt in range(12):
        tree=xml();nodes=list(tree.iter("node"))
        scroll=next(n for n in nodes if n.get("class")=="android.widget.ScrollView")
        sx1,sy1,sx2,sy2=map(int,re.findall(r"\d+",scroll.get("bounds","")))
        bar=next((n for n in nodes if n.get("class")=="android.widget.SeekBar" and n.get("content-desc")==label),None)
        direction=1
        if bar is not None:
            x1,y1,x2,y2=map(int,re.findall(r"\d+",bar.get("bounds","")))
            w,h=hit_bounds(bar)
            top=sy1+(sy2-sy1)//10;bottom=sy2-(sy2-sy1)//10
            print(f"Legacy {label}: attempt={attempt} bounds={bar.get('bounds')} viewport={scroll.get('bounds')} dp={w:.1f}x{h:.1f}")
            if w>=48 and h>=16 and bar.get("enabled")=="true" and y1>=top and y2<=bottom:
                if CAPTURE:
                    CAPTURE.mkdir(parents=True,exist_ok=True)
                    (CAPTURE/("legacy-"+label.lower()+".xml")).write_bytes(ET.tostring(tree,encoding="utf-8"))
                    screenshot("legacy-"+label.lower())
                return bar
            if y1<top:direction=-1
        else:
            print(f"Legacy {label}: attempt={attempt} not visible; viewport={scroll.get('bounds')}")
        x=sx1+max(1,(sx2-sx1)//50)
        mid=sy1+(sy2-sy1)//2;step=max(1,(sy2-sy1)//5)
        adb("shell","input","swipe",str(x),str(mid+direction*step//2),str(x),str(mid-direction*step//2),"450")
        time.sleep(.4)
    if CAPTURE:
        CAPTURE.mkdir(parents=True,exist_ok=True)
        (CAPTURE/("legacy-"+label.lower()+"-unreachable.xml")).write_bytes(ET.tostring(tree,encoding="utf-8"))
        screenshot("legacy-"+label.lower()+"-unreachable")
    raise AssertionError("Legacy visible enabled control not reachable: "+label)
def move_level(label,pattern,legacy=False):
    bar=legacy_level_control(label) if legacy else ensure_control(label,"android.widget.SeekBar")
    if legacy:
        w,h=hit_bounds(bar);assert w>=48 and h>=16
    else:check_hit(bar)
    x1,y1,x2,y2=map(int,re.findall(r"\d+",bar.get("bounds","")))
    # Native SeekBar input near the 70% mark. Derive from actual UI bounds.
    adb("shell","input","tap",str(x1+(x2-x1)*7//10),str((y1+y2)//2))
    for _ in range(5):
        values=[n.get("text","") for n in xml().iter("node")]
        matches=[v for v in values if re.fullmatch(pattern,v)]
        if matches:return matches[0]
        time.sleep(.4)
    raise AssertionError("Level change not reflected in UI: "+label)
def scroll_top():
    for _ in range(4):
        if any(n.get("text")=="Ambient Sounds" and n.get("class")=="android.widget.TextView" for n in xml().iter("node")):return
        swipe_scroll(False)
    raise AssertionError("Transport button unreachable")

def swipe_scroll(down):
    tree=xml()
    scroll=next(n for n in tree.iter("node") if n.get("class")=="android.widget.ScrollView")
    x1,y1,x2,y2=map(int,re.findall(r"\d+",scroll.get("bounds","")))
    x=(x1+x2)//2
    low=y1+(y2-y1)*3//4;high=y1+(y2-y1)//4
    start,end=(low,high) if down else (high,low)
    adb("shell","input","swipe",str(x),str(start),str(x),str(end),"350")
    time.sleep(.4)
def check_changelog():
    # Exhaust the bounded scroll to reach the actual About button; no playback.
    scroll_top()
    for _ in range(10):
        try:
            button=wait_text("What's new",seconds=2,widget="android.widget.Button")
            # Require a complete target within the application's visible scroll.
            x1,y1,x2,y2=map(int,re.findall(r"\d+",button.get("bounds","")))
            sc=next(n for n in xml().iter("node") if n.get("class")=="android.widget.ScrollView")
            sx1,sy1,sx2,sy2=map(int,re.findall(r"\d+",sc.get("bounds","")))
            if min(hit_bounds(button))>=47 and sy1<=y1 and y2<=sy2 and y2<=screen_size()[1]*0.9:
                tap_node(button);break
        except AssertionError:pass
        swipe_scroll(True)
    else:raise AssertionError("What's new control not reachable")
    wait_text("Changes in this Android build. Works offline.")
    rows=json.loads((pathlib.Path(__file__).resolve().parents[1]/"app/src/main/assets/changelog.json").read_bytes())["releases"]
    row=rows[0]
    prior=next(r for r in rows if r["version"]=="0.2.0")
    current_note=next(c["kind"]+" · "+c["text"] for c in row["changes"] if "android" in c["platforms"])
    prior_note=next(c["kind"]+" · "+c["text"] for c in prior["changes"] if "android" in c["platforms"])
    excluded="Initial native iPhone source candidate"
    def reveal_note(label):
        for _ in range(10):
            tree=xml()
            assert not any(excluded in (n.get("text") or "") for n in tree.iter("node")),"iPhone-only note shown on Android"
            sc=next(n for n in tree.iter("node") if n.get("class")=="android.widget.ScrollView")
            _,sy1,_,sy2=map(int,re.findall(r"\d+",sc.get("bounds","")))
            for n in tree.iter("node"):
                if n.get("text")==label:
                    nx1,ny1,nx2,ny2=map(int,re.findall(r"\d+",n.get("bounds","")))
                    if nx2>nx1 and sy1<=ny1<ny2<=sy2:return
            swipe_scroll(True)
        raise AssertionError("Packaged change note unreachable: "+label)
    reveal_note(row["version"]+" · "+row["date"])
    reveal_note(current_note)
    screenshot("whats-new")
    reveal_note(prior["version"]+" · "+prior["date"])
    reveal_note(prior_note)
    tap("Close")
    assert not fg(),"Opening change notes start playback"
    scroll_top()
    wait_text("Play")
def choose_timer():
    spinner=ensure_control("Sleep timer","android.widget.Spinner")
    check_hit(spinner);tap_node(spinner);tap("15 minutes")
    scroll_top()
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
    result=adb("shell","am","start","-W","-n",P+"/.MainActivity")
    m=re.search(r"TotalTime:\s*(\d+)",result)
    if m:print("Emulator activity launch TotalTime ms:",m.group(1))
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
        legacy=select_prior_sound()
        prior_volume=move_level("Volume",r"(?:Volume · )?[5-8]\d%",legacy=legacy).split(" · ")[-1]
        prior_bass=move_level("Bass",r"(?:Bass · )?\+[2-3]\.\d dB",legacy=legacy).split(" · ")[-1]
        print(f"Previous signed settings set: Train selection, volume={prior_volume}, bass={prior_bass}")
        adb("shell","am","force-stop",P)
        wait_fg(False)
    adb("install","-r",a.apk)
    adb("shell","input","keyevent","KEYCODE_WAKEUP")
    adb("shell","wm","dismiss-keyguard")
    launch();wait_text("Play")
    screenshot("01-ready")
    if a.previous_apk:
        assert_selected_sound("Deep rail")
        ensure_control("Volume","android.widget.SeekBar")
        assert any(n.get("text")==prior_volume for n in xml().iter("node")),"Previous signed app volume lost on upgrade"
        ensure_control("Bass","android.widget.SeekBar")
        assert any(n.get("text")==prior_bass for n in xml().iter("node")),"Previous signed app bass lost on upgrade"
        scroll_top()
    check_hit(wait_text("Play",widget="android.widget.Button"))
    check_changelog()
    open_library("Train");check_hit(sound("Deep rail"));screenshot("02-library");tap("Close")
    for name in ("737 cabin","A320 cabin","White noise","Pink noise","Brown noise","Smooth rail","Deep rail"):
        select_sound(name)
    pin=wait_text("Pin current sound as favorite",widget="android.widget.Button");check_hit(pin);tap_node(pin)
    wait_text("Select favorite: Deep rail",widget="android.widget.Button")
    screenshot("03-favorite")
    select_sound("737 cabin");tap("Replace favorite with current sound")
    wait_text("Select favorite: 737 cabin")
    select_sound("Deep rail");tap("Replace favorite with current sound")
    wait_text("Select favorite: Deep rail")
    select_sound("737 cabin")
    tap("Select favorite: Deep rail");assert_selected_sound("Deep rail")
    assert not fg(),"Selecting a favorite must not start playback"
    tap("Remove current favorite")
    assert not any(n.get("content-desc","").startswith("Select favorite:") for n in xml().iter("node")),"Removed favorite still pinned"
    tap("Pin current sound as favorite");wait_text("Select favorite: Deep rail")
    volume=move_level("Volume",r"(?:[5-8]\d)%")
    bass=move_level("Bass",r"\+[2-3]\.\d dB")
    screenshot("04-levels")
    scroll_top()
    tap("Play");wait_text("Playing");wait_text("Stop");wait_fg(True)
    screenshot("05-playing")
    choose_timer()
    screenshot("06-timer")
    assert "Deep rail" in adb("shell","dumpsys","media_session"),"Media session title not published"
    # Actual active switches into both approved long recorded cabins and
    # back to continuous rail; PLAYING requires exact selection-ready callback.
    for choice in ("737 cabin","A320 cabin","Deep rail"):
        select_sound(choice);wait_text("Playing",seconds=90);wait_fg(True)
        assert choice in adb("shell","dumpsys","media_session"),"Media session title not updated after prepared switch"
    screenshot("06b-switch-playback")
    rotate(True);wait_text("Stop");wait_fg(True);screenshot("07-landscape")
    rotate(False);wait_text("Stop");wait_fg(True)
    adb("shell","input","keyevent","KEYCODE_HOME")
    time.sleep(3);wait_fg(True)
    adb("shell","input","keyevent","KEYCODE_SLEEP");time.sleep(5);wait_fg(True)
    adb("shell","input","keyevent","KEYCODE_WAKEUP")
    adb("shell","wm","dismiss-keyguard");launch();wait_text("Stop")
    tap("Stop");wait_text("Play");wait_fg(False)
    screenshot("08-stopped")
    assert not any((n.get("text") or "").startswith("Stops in ") for n in xml().iter("node")),"Stop did not clear timer"
    adb("shell","am","force-stop",P);time.sleep(1);wait_fg(False)
    launch();wait_text("Play")
    assert_selected_sound("Deep rail")
    wait_text("Select favorite: Deep rail",widget="android.widget.Button")
    ensure_control("Volume","android.widget.SeekBar")
    assert any(n.get("text")==volume for n in xml().iter("node")),"Volume not retained"
    ensure_control("Bass","android.widget.SeekBar")
    assert any(n.get("text")==bass for n in xml().iter("node")),"Bass not retained"
    scroll_top()
    # Verify reflow at increased system font scale on this isolated emulator.
    original_scale=adb("shell","settings","get","system","font_scale").strip()
    try:
        adb("shell","settings","put","system","font_scale","1.5");time.sleep(1);launch()
        check_hit(wait_text("Play",widget="android.widget.Button"));screenshot("09-large-text")
        aircraft=ensure_control("Aircraft","android.widget.Button");check_hit(aircraft);screenshot("09b-large-text-library")
        assert hit_bounds(aircraft)[0]>=180,"Large-text library did not reflow to full-width rows"
        check_changelog()
        assert not fg(),"Unexpected playback after font configuration change"
    finally:
        if original_scale=="null":adb("shell","settings","delete","system","font_scale")
        else:adb("shell","settings","put","system","font_scale",original_scale)
        time.sleep(1);launch();wait_text("Play")
    assert not fg(),"Unexpected restart"
    adb("shell","cmd","uimode","night","no");time.sleep(.5);launch();wait_text("Play")
    screenshot("10-system-light")
    assert not fg(),"Unexpected playback after light system setting"
    adb("shell","cmd","uimode","night","yes");time.sleep(.5);launch();wait_text("Play")
    screenshot("11-system-dark")
    assert not fg(),"Unexpected playback after dark system setting"
    # Also exercise a 393dp phone-size viewport, using only this disposable emulator.
    try:
        adb("shell","wm","size","393x852");adb("shell","wm","density","160");time.sleep(1);launch()
        check_hit(wait_text("Play",widget="android.widget.Button"))
        wait_text("Select favorite: Deep rail")
        assert screen_size()==(393,852),"393dp emulator viewport did not apply"
        screenshot("12-wide-phone")
        assert not fg(),"Unexpected playback after display-size change"
    finally:
        adb("shell","wm","size","reset");adb("shell","wm","density","reset");time.sleep(1);launch();wait_text("Play")
    tap("Play");wait_text("Playing");wait_text("Stop");wait_fg(True)
    adb("shell","am","force-stop",P);wait_fg(False)
    adb("shell","rm","-f",UI_PATH)
    print("Isolated Android launch, selection, foreground playback, screen-off, resume, Stop, settings, and force-stop passed")
