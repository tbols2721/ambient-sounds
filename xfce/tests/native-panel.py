#!/usr/bin/env python3
"""Actual Xfce accessible UI, process and Pulse null-sink smoke. Disposable fixture only."""
import gi, os, pathlib, subprocess, sys, time
gi.require_version('Atspi','2.0')
from gi.repository import Atspi, GLib
assert os.environ.get('AMBIENT_XFCE_DISPOSABLE')=='yes'
assert not pathlib.Path('/dev/snd').exists()
server=f'unix:/run/user/{os.getuid()}/pulse/native'
def pulse(*args):
    return subprocess.check_output(['pactl','--server='+server,*args],text=True,timeout=5).strip()
def wait(fn, label, seconds=15):
    until=time.monotonic()+seconds
    while time.monotonic()<until:
        result=fn()
        if result:return result
        time.sleep(.1)
    raise AssertionError(label)
Atspi.init()
def find(name,show=True):
    def walk(n,depth=0):
        if depth>15:return None
        try:
            if n.get_name()==name and (not show or n.get_state_set().contains(Atspi.StateType.SHOWING)):return n
            for i in range(min(n.get_child_count(),80)):
                c=n.get_child_at_index(i)
                if c:
                    found=walk(c,depth+1)
                    if found:return found
        except GLib.Error:pass
        return None
    return walk(Atspi.get_desktop(0))
def node(name,show=True):return wait(lambda:find(name,show),f'missing visible {name}')
def click(name):
    a=node(name).get_action_iface()
    assert a.get_n_actions()>0 and a.do_action(0),name
def renderer_count():
    # Inspect only the known exact renderer class in this disposable process namespace.
    result=0
    for p in pathlib.Path('/proc').iterdir():
        if not p.name.isdigit():continue
        try:
            if (p/'comm').read_text().strip()=='java' and b'io.github.tbols2721.ambientsounds.DesktopPlayer' in (p/'cmdline').read_bytes().split(b'\0'):result+=1
        except (FileNotFoundError,PermissionError,ProcessLookupError):pass
    return result
def input_count():return len(pulse('list','sink-inputs','short').splitlines())
def stopped():
    return renderer_count()==0 and input_count()==0
def one_stream():
    return renderer_count()==1 and input_count()==1
def screen(label):
    target=pathlib.Path(os.environ['AMBIENT_EVIDENCE'])/(label+'.png')
    subprocess.run(['import','-window','root',str(target)],check=True,timeout=10)
def select_sound(name):
    click('Choose ambient sound')
    click(name)
def slider(name,value):
    v=node(name).get_value_iface()
    assert v.set_current_value(value)
    wait(lambda:abs(v.get_current_value()-value)<.11,name)
def ready():
    node('Play selected ambient sound')
    assert stopped(),'Panel auto-started or another stream/device exists'
if sys.argv[1]=='first':
    assert pulse('get-default-sink')=='ambient_test'
    assert len(pulse('list','sinks','short').splitlines())==1
    ready()
    click('Play selected ambient sound')
    click('Ambient Sounds settings')
    node('Playing · 737 cabin')
    assert wait(one_stream,'exact local playback stream missing')
    title=node('Ambient Sounds');geo=title.get_component_iface().get_extents(Atspi.CoordType.SCREEN)
    assert geo.y>=40 and geo.width>0 and geo.height>0,'Settings clipped to panel'
    slider('Volume percent',45);slider('Bass boost in decibels',2.5)
    click('Pin selected as favorite');node('Remove favorite')
    screen('settings-737')
    select_sound('Deep rail');node('Playing · Deep rail');assert wait(one_stream,'one stream after switch')
    click('Stop ambient sound');node('Ready · Deep rail');assert wait(stopped,'stop left a renderer or output stream')
    # Play pinned 737 via existing favorite control.
    click('Play favorite');node('Playing · 737 cabin');assert wait(one_stream,'favorite stream missing')
    # Remove the exact synthetic output after creating an alternative. No real sound card exists.
    other=pulse('load-module','module-null-sink','sink_name=ambient_test_second')
    assert other.isdigit()
    assert pulse('get-default-sink')=='ambient_test'
    module=os.environ['AMBIENT_TEST_MODULE'];assert module.isdigit()
    pulse('unload-module',module)
    node('Output unavailable · 737 cabin');assert wait(stopped,'output loss did not stop renderer')
    pulse('set-default-sink','ambient_test_second')
    select_sound('Deep rail');node('Ready · Deep rail');assert stopped()
    click('Play selected ambient sound');node('Playing · Deep rail');assert wait(one_stream,'explicit replay failed')
    # Quit/restart is performed by the shell fixture; settings must survive, playback must not.
    screen('settings-deep-rail')
elif sys.argv[1]=='restart':
    ready();click('Ambient Sounds settings');node('Ready · Deep rail')
    assert abs(node('Volume percent').get_value_iface().get_current_value()-45)<.11
    assert abs(node('Bass boost in decibels').get_value_iface().get_current_value()-2.5)<.11
    click('Play favorite');node('Playing · 737 cabin');assert wait(one_stream,'favorite not persisted')
    click('Stop ambient sound');node('Ready · 737 cabin');assert wait(stopped,'final stop left owned process')
    click('Close settings');wait(lambda:not find('Close settings'),'settings did not close')
else:raise AssertionError('Unknown fixture phase')
print('Actual native phase passed:',sys.argv[1],flush=True)
