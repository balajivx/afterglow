"""Simulated MG + Android Auto against Pixel Controls on the phone (USB adb). Emulates:
 - Android Auto switching Wi-Fi back on ~5 s after it goes off (seen 9 Dec, every time),
 - the wireless session dropping ~2 s after Wi-Fi off and reconnecting ~15 s after Wi-Fi is back,
 - the car taking the cable ONLY if it is plugged in while no wireless session runs (else ignored)."""
import subprocess, sys, time, re, os
S = os.environ.get("ANDROID_SERIAL", ""); CAR = "SimMG"; PORT = "data:1300mA:5000mV"
def sh(cmd): return subprocess.run(["adb"] + (["-s", S] if S else []) + ["shell", cmd], capture_output=True, text=True).stdout.strip()
def hook(args): sh("am broadcast -n com.pixelcontrols/.auto.SimReceiver " + args + " >/dev/null")
def wifi(): return sh("settings get global wifi_on") != "0"
def carlog(): return sh("run-as com.pixelcontrols cat shared_prefs/carlog.xml").replace("&#10;", "\n")
results = []
def ok(cond, what):
    results.append((bool(cond), what)); print(("  PASS  " if cond else "  FAIL  ") + what, flush=True)

class AA:
    def __init__(s): s.aa = False; s.acc = False; s.plugged = False; s.connected = False; s.off_since = None; s.on_since = time.time(); s.reenables = 0; s.wireless_seen = []
    def set_aa(s, v): s.aa = v; hook("--ez aa " + ("true" if v else "false"))
    def set_acc(s, v): s.acc = v; hook("--ez accessory " + ("true" if v else "false"))
    def tick(s):
        w = wifi(); now = time.time()
        if not s.connected: return w
        if not w:
            s.on_since = None
            if s.off_since is None: s.off_since = now
            if s.aa and not s.acc and now - s.off_since > 2: s.set_aa(False)        # wireless session drops
            if now - s.off_since > 5: sh("svc wifi enable"); s.reenables += 1; s.off_since = None   # AA turns Wi-Fi back on
        else:
            s.off_since = None
            if s.on_since is None: s.on_since = now
            if not s.aa and now - s.on_since > 15: s.set_aa(True); s.wireless_seen.append(now)   # wireless reconnects
        return w
    def run(s, secs):
        end = time.time() + secs
        while time.time() < end: s.tick(); time.sleep(1)
    def plug(s):
        sh("dumpsys battery set ac 1"); s.plugged = True
        if s.aa and not s.acc: print("   (car ignores cable: wireless running)", flush=True)
        else: s.set_acc(True); time.sleep(1); s.set_aa(True)      # car's USB handshake -> wired Android Auto
    def unplug(s):
        sh("dumpsys battery unplug"); s.plugged = False
        if s.acc: s.set_acc(False); s.set_aa(False)

def setup():
    sh("svc wifi enable"); time.sleep(3)
    hook(f"--ez connected false"); time.sleep(1)
    hook(f"--es forgetcar {CAR}"); hook("--ez simreset true"); sh("dumpsys battery unplug")
def learn_car(a):
    # first drive: wireless seen -> the app learns this car has wireless Android Auto; and its AA port
    hook(f"--ez data true --es port {PORT}"); a.connected = True; a.set_aa(True)
    hook(f"--es car {CAR} --ez connected true"); time.sleep(25)
    kind = sh("run-as com.pixelcontrols cat shared_prefs/car.xml")
    ok(f'kind_{CAR}">wireless' in kind, "setup: app learned SimMG has wireless Android Auto")
    hook("--ez connected false"); a.connected = False; time.sleep(2)
    # its Android Auto port: as if the user answered the port question once
    sh("dumpsys battery set ac 1"); hook(f"--es car {CAR} --ez connected true"); time.sleep(3); hook("--es answer yes"); time.sleep(1)
    hook("--ez connected false"); sh("dumpsys battery unplug"); a.set_aa(False); time.sleep(2)
    sh("svc wifi enable"); time.sleep(3)
def connect(a):
    a.__init__(); a.connected = True; hook(f"--es car {CAR} --ez connected true"); time.sleep(2)
def disconnect(a):
    hook("--ez connected false"); a.connected = False; time.sleep(2); sh("dumpsys battery unplug"); a.set_aa(False); a.set_acc(False); time.sleep(2)
    if not wifi(): sh("svc wifi enable"); time.sleep(3)
def mark(): return time.strftime("%H:%M:%S")

def main():
    which = sys.argv[1:] or ["S1", "S2", "S3", "S4", "S5"]
    a = AA(); setup(); learn_car(a)
    if "S1" in which:
        print("== S1: this morning's late plug-in: car connects, cable in at 79 s"); connect(a)
        ok(not wifi(), "S1 wireless held off at connect (Wi-Fi off)")
        a.run(77); ok(not a.wireless_seen, f"S1 wireless kept off for 77 s although AA re-enabled Wi-Fi {a.reenables}x (old app gave up after 8)")
        a.plug(); a.run(12)
        ok(a.acc and a.aa, "S1 cable in while wireless held off -> car took the cable (wired)")
        ok("wired Android Auto running" in carlog().split("car connected")[0], "S1 app logged wired Android Auto running")
        disconnect(a)
    if "S2" in which:
        print("== S2: no cable: wireless after the 2-minute hold"); connect(a); t = time.time()
        a.run(110); ok(not a.wireless_seen, "S2 still held at 110 s")
        a.run(30); ok(wifi() or a.wireless_seen, f"S2 Wi-Fi back for wireless after the hold ({int(time.time()-t)} s)")
        ok(a.wireless_seen and a.wireless_seen[0] - t > 115, "S2 wireless only after ~2 min")
        disconnect(a)
    if "S3" in which:
        print("== S3: wireless running, cable in (ignored) -> app ends wireless -> replug prompt -> replug -> wired")
        sh("svc wifi enable"); connect(a); hook("--ez aa true"); a.aa = True
        # get past the hold: tap-to-wireless equivalent = let the hold end quickly via tile is S5; here: connect while already plugged? no: simulate hold over by waiting
        a.run(140); ok(a.aa and not a.acc, "S3 wireless running after the hold")
        a.plug(); a.run(6); ok(not wifi() or not a.aa, "S3 cable ignored by car -> app switched Wi-Fi off")
        a.run(4)
        log = carlog().split("car connected")[0]
        ok("asked to replug now" in log and "wireless ended" in log, "S3 replug prompt came AFTER wireless ended")
        a.run(50); ok(not a.aa, f"S3 wireless kept off 60 s while waiting for the replug (AA re-enabled Wi-Fi {a.reenables}x)")
        a.unplug(); time.sleep(3); a.plug(); a.run(8)
        ok(a.acc and a.aa, "S3 replug while wireless off -> wired")
        ok("wired Android Auto running" in carlog().split("car connected")[0], "S3 app logged wired Android Auto running")
        disconnect(a)
    if "S4" in which:
        print("== S4: as S3 but never replugged: Wi-Fi back after 2.5 min"); connect(a); hook("--ez aa true"); a.aa = True
        a.run(140); a.plug(); t = time.time(); a.run(140); ok(not a.aa or not (a.wireless_seen and a.wireless_seen[-1] > t), "S4 wireless still held at 140 s")
        a.run(25); log = carlog().split("car connected")[0]
        ok("Wi-Fi back on" in log, "S4 gave up after 2.5 min with no replug: Wi-Fi back on (wireless works)")
        disconnect(a)
    if "S5" in which:
        print("== S5: want wireless: tap the Android Auto tile during the hold"); connect(a); time.sleep(2)
        ok(not wifi(), "S5 held off at connect")
        sh("input keyevent WAKEUP"); sh("cmd statusbar expand-settings"); time.sleep(4)
        sh("cmd statusbar click-tile com.pixelcontrols/.auto.AutoTileService"); time.sleep(4); sh("cmd statusbar collapse")
        ok(wifi(), "S5 tile tap: Wi-Fi on at once")
        a.run(25); ok(a.aa and not a.acc, "S5 wireless Android Auto connects, app doesn't fight it")
        a.run(100); ok(wifi() and a.aa, "S5 still wireless 2 min later (hold end changes nothing)")
        disconnect(a)
    if "S6" in which:
        print("== S6: wired, then want wireless: unplug -> Wi-Fi back ~15 s -> wireless"); connect(a)
        a.run(10); a.plug(); a.run(10); ok(a.acc and a.aa, "S6 wired (plugged during the hold)")
        a.unplug(); t = time.time(); a.run(40)
        ok(wifi() and a.aa and not a.acc, f"S6 unplugged: wireless Android Auto back within 40 s")
        disconnect(a)
    hook(f"--es forgetcar {CAR}"); hook("--ez simreset true"); sh("dumpsys battery reset")
    if not wifi(): sh("svc wifi enable")
    f = [w for p, w in results if not p]
    print(f"\n{len(results)-len(f)} passed, {len(f)} failed"); [print("  FAILED:", w) for w in f]
main()
