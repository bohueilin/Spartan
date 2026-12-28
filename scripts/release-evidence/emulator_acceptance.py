#!/usr/bin/env python3
"""Spartan release-candidate acceptance on an isolated Android emulator, with synthetic data only.

The driver installs the candidate APK on one emulator, drives the app the way a tester would
(adb input + uiautomator), checks what each scenario claims and writes evidence (screenshots,
on-screen text, app-file listings, database copies) under --out. It needs a POSIX host (fcntl)
and Python 3.9 or later (zoneinfo), standard library only; run it with `python3 -I`.

Safety
- Every adb call carries `-s SERIAL`, and SERIAL must look like `emulator-NNNN`. Nothing but a
  read of the target's properties runs until they show ro.boot.qemu=1 (or ro.kernel.qemu=1), a
  non-empty AVD name given with --avd (ro.boot.qemu.avd_name or ro.kernel.qemu.avd_name) and an
  English locale. The check is repeated before every scenario, before every restore and after
  every adbd restart, also one whose root or unroot call timed out (only the wait for adbd and an
  `id -u` read run before it). A physical phone can never pass it. A target that answers with
  another identity stops the run at once, restoring nothing more; the scenario keeps the restore
  errors found before that. One that does not answer ends the scenario as ERROR, and the restore
  is still attempted (a restore step that finds no answer is skipped and counted as a restore
  error).
- One run per serial: the driver holds an exclusive flock(2) on spartan-emulator-acceptance-
  SERIAL.lock in --lock-dir (default: the system temporary folder, tempfile.gettempdir(), which
  follows TMPDIR) for the whole run and prints the file's path. The file is opened without
  following links and must be a regular file of the current user. A shell harness that drives
  the same emulator should flock the same file.
- Only com.spartan is installed, uninstalled or inspected. App files are read as root (adb root,
  available on userdebug and eng emulator images), so release builds need not be debuggable.
  Each fresh install clears the emulator's main, crash and events log buffers (upgrade's
  in-place update does not, so the previous build's crashes still count).
- Nothing from outside com.spartan is written to the evidence folder: notifications come from
  `dumpsys notification --noredact p com.spartan` and only com.spartan records are kept; the events
  log is filtered to com.spartan lines before anything is written; crashes and ANRs come from the
  app uid's crash log, its exit records and its am_crash/am_anr events; screenshots and screen
  text are taken only while com.spartan, or a system picker or permission prompt the driver
  opened, is in front. The photo picker must list exactly the driver's own pictures (by count,
  thumbnails and labels): one that lists anything else, cloud items included, is refused before
  anything is captured, and it is screenshotted only when every text on it is one the driver knows.
- Inputs are synthetic. The import scenario pushes only files that FIXTURES.txt from
  make_fixtures.py lists with a matching SHA-256. The photo scenarios generate their own PNGs,
  with synthetic EXIF, and refuse to run when the emulator's media store holds other pictures.
  The import scenario refuses when Download holds anything else.
- Device state the driver changes is snapshotted first and restored after every scenario, also
  after a failure, an exception or SIGTERM: animation scales, font scale, display size and
  density, rotation, airplane mode, Wi-Fi, mobile data, automatic time and time zone, the time
  zone, the wall clock (to the host's) and adb root. Every restore is read
  back, and a difference counts as a restore error. After a restore with errors the driver waits
  and restores once more; if errors remain, no later scenario runs. Airplane mode is read back
  when it is set (on means no default network is left). Files the driver puts in shared storage
  are deleted and dropped from the media store. Battery and Doze overrides are reset only when
  they were not already overridden before the run.
- --out must be a new or empty folder outside any git work tree. summary.json records file
  names and SHA-256 hashes, not host paths.
- Time zones: the zone-dependent scenarios (reminder, reminder-*, time-rollover) set TEST_ZONE
  themselves. The others run in the emulator's own zone, normally the host's, so local times in
  their evidence (screenshots, photo-picker labels, package install times) show its UTC offset;
  settings-*.json withhold only the zone's name.

Results
  PASS          every check the scenario lists passed
  FAIL          a check failed (even if another part could not be measured); the folder holds the evidence
  ERROR         the driver could not finish the scenario, or refused an unsafe input
  INCONCLUSIVE  everything measured passed, but the run could not exercise part of the claim; the result says why
  CAPTURED      screens captured for human review without a crash; nothing else is claimed
Exit status: 0 when every scenario is PASS or CAPTURED, 3 when the rest are INCONCLUSIVE,
1 on any FAIL or ERROR or an incomplete restore, 2 when the run was refused before it started.

Usage (python3 -I)
  emulator_acceptance.py --serial emulator-5554 --avd AVD --apk CANDIDATE.apk --out DIR SCENARIO...
  emulator_acceptance.py ... --from PREVIOUS.apk upgrade
  emulator_acceptance.py ... --fixtures FIXTURES_DIR import        (FIXTURES_DIR from make_fixtures.py)
  emulator_acceptance.py --list
  emulator_acceptance.py --self-test
adb is found through ANDROID_HOME, ANDROID_SDK_ROOT or PATH. Generate the fixtures on the day of
the run: import is INCONCLUSIVE unless set A ends on the emulator's local date.
"""
import argparse
import contextlib
import csv
import fcntl
import hashlib
import html
import io
import json
import os
import re
import resource
import shlex
import shutil
import signal
import sqlite3
import stat
import struct
import subprocess
import sys
import tarfile
import tempfile
import time
import traceback
import zlib
from datetime import date, datetime, timedelta, timezone
from pathlib import Path
from unittest import mock
from zoneinfo import ZoneInfo

PKG = "com.spartan"
ACTIVITY = PKG + "/.MainActivity"
TABS = ("Today", "Insights", "Progress", "You")
PICKER_PKGS = (
    "com.google.android.documentsui", "com.android.documentsui",
    "com.google.android.providers.media.module", "com.android.providers.media.module",
)
PERMISSION_PKGS = ("com.google.android.permissioncontroller", "com.android.permissioncontroller")
SHARE_SHEET_PKGS = ("com.android.intentresolver", "android")
# Everything the photo picker shows besides its media items when it lists only the driver's pictures.
PICKER_TEXTS = {"This app can only access the photos you select", "Recent", "Photos", "Albums",
                "Cancel", "More options"}
SAMPLE_LABEL = "Sample data"  # what the app writes beside sample readings (SampleLabel)
REFLECTION_TITLE = "How did today feel?"  # the evening reflection sheet
REFLECTION_HOUR = 18  # the app offers the reflection from this local hour on
DEFAULT_FREQUENCY = "every day"  # a reminder's frequency until the user changes it; the driver never does
SYNTH = "spartan-synthetic"
EXIF_MARKER = "SPARTAN-SYNTHETIC-EXIF"
FIXTURE_MARKER = "not real health data"
REMOTE_FIXTURES = "/sdcard/Download/" + SYNTH
REMOTE_PICTURES = "/sdcard/Pictures"
IMAGES = "content://media/external/images/media"
LEGACY_REMOTE = ("/sdcard/acc-ui.xml",)  # left by earlier versions of this driver
RESTORE_RETRY_WAIT = 30  # seconds before a restore that left errors runs once more
WHOOP_FILES = ("physiological_cycles.csv", "sleeps.csv", "workouts.csv", "journal_entries.csv")
REMINDER_TITLES = ("Exercise", "Health logging")
MONTHS = ("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
WEEKDAYS = ("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
# Zone-dependent scenarios set this zone themselves, so their expectations do not depend on the
# host. The other scenarios keep the emulator's own zone (see "Time zones" above).
TEST_ZONE = "America/Los_Angeles"
WORK_STATES = {0: "ENQUEUED", 1: "RUNNING", 2: "SUCCEEDED", 3: "FAILED", 4: "BLOCKED", 5: "CANCELLED"}
LIVE_WORK = (0, 1)
# Today's own date line, in this build ("Thursday, Dec 24") or an earlier one ("Today · Dec 24").
HEADER = re.compile(r"^(?:%s|Today ·) ((?:%s) \d+)$" % ("|".join(d + "," for d in WEEKDAYS), "|".join(MONTHS)))
# The line under a plan step: "10 min", "10 min · Completed", "10 min · Morning".
DURATION_LINE = re.compile(r"^(\d+ min)( · .+)?$")
SYSTEM_TABLES = {"android_metadata", "room_master_table", "sqlite_sequence"}
ERASED_PREF_KEYS = {"sample_data_enabled", "demo_seed_completed"}
TOKEN_KEYSETS = {"__androidx_security_crypto_encrypted_prefs_key_keyset__",
                 "__androidx_security_crypto_encrypted_prefs_value_keyset__"}
# Files an emptied app may keep (paths under /data/data/com.spartan). Contents of the
# databases, the preferences file and the token file are checked separately.
AFTER_ERASE_ALLOWED = tuple(re.compile(p) for p in (
    r"databases/spartan\.db(-wal|-shm|-journal)?",
    r"no_backup/androidx\.work\.workdb(-wal|-shm|-journal)?",
    r"files/datastore/spartan_preferences\.preferences_pb",
    r"files/datastore/GlanceAppWidgetManager\.preferences_pb",
    r"files/profileInstalled",
    r"shared_prefs/spartan_secure_tokens\.xml",
    r"cache/[\w.-]+\.lck",
    r"cache/data/user/0/com\.spartan/no_backup/androidx\.work\.workdb\.lck",
    r"cache/oat_primary/.+",
    r"code_cache/.+",
))
EVENT_TAGS = ("notification_enqueue", "notification_cancel", "notification_canceled", "am_crash", "am_anr")
ALLOWED_AVDS = set()
ADB = "adb"
SCRUB = []  # (text, replacement) pairs removed from anything written to the evidence folder


class Fail(Exception):
    """A step could not be completed (or the target did not answer); the scenario ends as ERROR."""


class Refuse(Exception):
    """An input or the emulator's content is not safe to use; the scenario ends as ERROR."""


class WrongTarget(Exception):
    """The serial is not the guarded emulator (not an emulator serial, or it answers as another
    device): the run stops at once."""


# ---- host helpers ------------------------------------------------------------------------------
def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def scrub(text):
    for old, new in SCRUB:
        text = text.replace(old, new)
    return text


def find_adb():
    for var in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        root = os.environ.get(var)
        if root and (Path(root) / "platform-tools" / "adb").is_file():
            return str(Path(root) / "platform-tools" / "adb")
    return shutil.which("adb")


def inside_git_work_tree(path):
    folder = os.path.realpath(path)
    while True:
        if os.path.exists(os.path.join(folder, ".git")):
            return True
        parent = os.path.dirname(folder)
        if parent == folder:
            return False
        folder = parent


class SerialLock:
    """One driver per emulator: an exclusive flock(2) on [folder]/spartan-emulator-acceptance-
    SERIAL.lock, taken on creation (or Refuse) and held until the with-block ends. The file is
    opened without following a link and must be a regular file of this user with one name; it is
    rewritten (with this pid) only once the lock is held."""

    def __init__(self, serial, folder):
        self.path = Path(folder) / ("spartan-emulator-acceptance-%s.lock" % serial)
        try:
            fd = os.open(str(self.path), os.O_RDWR | os.O_CREAT | os.O_NOFOLLOW | getattr(os, "O_CLOEXEC", 0), 0o600)
        except OSError as e:
            raise Refuse("cannot open the lock file %s (%s)" % (self.path, e.strerror))
        st = os.fstat(fd)
        if not stat.S_ISREG(st.st_mode) or st.st_uid != os.getuid() or st.st_nlink != 1:
            os.close(fd)
            raise Refuse("%s is not a regular file of this user with a single name" % self.path)
        try:
            fcntl.flock(fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except OSError:
            os.close(fd)
            raise Refuse("another run holds %s" % self.path)
        os.ftruncate(fd, 0)
        os.write(fd, b"%d\n" % os.getpid())
        self.fd = fd

    def __enter__(self):
        return self

    def __exit__(self, *exc):
        fcntl.flock(self.fd, fcntl.LOCK_UN)
        os.close(self.fd)


def java_hash(text):
    """String.hashCode(): the notification id Spartan derives from a reminder id."""
    h = 0
    for ch in text:
        h = (31 * h + ord(ch)) & 0xFFFFFFFF
    return h - (1 << 32) if h >= 1 << 31 else h


# ---- time helpers ------------------------------------------------------------------------------
MAX_LONG = 9223372036854775807
MIN_PERIODIC_MS = 15 * 60 * 1000


def next_run_ms(rec):
    """WorkManager's next run for a periodic job without flex (WorkSpec.calculateNextRunTime)."""
    override = rec.get("next_schedule_time_override", MAX_LONG)
    if override is not None and override != MAX_LONG:
        return override if rec["period_count"] == 0 else max(override, rec["last_enqueue_time"] + MIN_PERIODIC_MS)
    if rec["period_count"] == 0:
        return rec["last_enqueue_time"] + (rec.get("initial_delay") or 0)
    return rec["last_enqueue_time"] + rec["interval_duration"]


def next_local(after_epoch_s, zone, hour, minute):
    """The first hour:minute in [zone] strictly after the instant: the app's rule
    (ReminderScheduler.nextReminderAt). Instants are compared, never wall clocks, so a time in a
    DST gap moves later by the gap and an ambiguous time takes the earlier offset, as in java.time."""
    now = datetime.fromtimestamp(after_epoch_s, zone)
    cand = datetime(now.year, now.month, now.day, hour, minute, tzinfo=zone)
    if cand.timestamp() <= after_epoch_s:
        nxt = now.date() + timedelta(days=1)
        cand = datetime(nxt.year, nxt.month, nxt.day, hour, minute, tzinfo=zone)
    return datetime.fromtimestamp(cand.timestamp(), zone)


def local(ms, zone):
    return datetime.fromtimestamp(ms / 1000, zone).strftime("%Y-%m-%d %H:%M:%S %Z") if ms else None


def today_header(day):
    return "%s, %s %d" % (WEEKDAYS[day.weekday()], MONTHS[day.month - 1], day.day)


def short_date(day):
    return "%s, %s %d" % (WEEKDAYS[day.weekday()][:3], MONTHS[day.month - 1], day.day)


def picker_label(epoch_s, zone):
    """The photo picker's description for a picture modified at [epoch_s] (no EXIF date)."""
    t = datetime.fromtimestamp(epoch_s, zone)
    return "Photo taken on %s %d, %d, %d:%02d:%02d %s" % (
        MONTHS[t.month - 1], t.day, t.year, (t.hour % 12) or 12, t.minute, t.second, "AM" if t.hour < 12 else "PM")


def plain_spaces(text):
    return text.replace("\u202f", " ").replace("\u00a0", " ")


# ---- synthetic pictures with EXIF ---------------------------------------------------------------
def tiff_exif(orientation, description):
    """A big-endian TIFF block whose IFD0 holds ImageDescription and Orientation."""
    text = description.encode("ascii") + b"\0"
    entries = struct.pack(">HHII", 0x010E, 2, len(text), 8 + 2 + 12 * 2 + 4)
    entries += struct.pack(">HHIHH", 0x0112, 3, 1, orientation, 0)
    return b"MM\x00\x2a" + struct.pack(">IH", 8, 2) + entries + struct.pack(">I", 0) + text + b"\0" * (len(text) % 2)


def png_chunk(kind, data):
    return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF)


def synthetic_png(width, height, pixel, exif):
    rows = bytearray()
    for y in range(height):
        rows += b"\0" + b"".join(pixel(x, y) for x in range(width))
    return (b"\x89PNG\r\n\x1a\n" + png_chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)) +
            png_chunk(b"eXIf", exif) + png_chunk(b"IDAT", zlib.compress(bytes(rows), 9)) + png_chunk(b"IEND", b""))


def png_size(data):
    """(width, height) from a PNG's IHDR; None for anything else."""
    if data[:8] != b"\x89PNG\r\n\x1a\n" or data[12:16] != b"IHDR":
        return None
    return struct.unpack(">II", data[16:24])


def png_chunks(data):
    """[(kind, body, crc_ok)] for a PNG; [] for anything else."""
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        return []
    out, pos = [], 8
    while pos + 12 <= len(data):
        length, kind = struct.unpack(">I4s", data[pos:pos + 8])
        body = data[pos + 8:pos + 8 + length]
        crc = struct.unpack(">I", data[pos + 8 + length:pos + 12 + length])[0]
        out.append((kind, body, crc == zlib.crc32(kind + body) & 0xFFFFFFFF))
        pos += 12 + length
        if kind == b"IEND":
            break
    return out


def jpeg_exif(data):
    """The TIFF block of a JPEG's APP1 Exif segment, or None."""
    if data[:2] != b"\xff\xd8":
        return None
    pos = 2
    while pos + 4 <= len(data) and data[pos] == 0xFF:
        marker = data[pos + 1]
        if marker in (0xD9, 0xDA):
            break
        length = struct.unpack(">H", data[pos + 2:pos + 4])[0]
        payload = data[pos + 4:pos + 2 + length]
        if marker == 0xE1 and payload.startswith(b"Exif\0\0"):
            return payload[6:]
        pos += 2 + length
    return None


def exif_block(data):
    """EXIF (TIFF) bytes from a PNG eXIf chunk or a JPEG APP1 Exif segment; None when absent."""
    for kind, body, _ in png_chunks(data):
        if kind == b"eXIf":
            return body[6:] if body.startswith(b"Exif\0\0") else body
    return jpeg_exif(data)


def ifd0(tiff):
    """IFD0 tags of a TIFF block: SHORT and LONG as int, ASCII as str."""
    order = {b"MM": ">", b"II": "<"}.get(tiff[:2])
    if not order:
        raise ValueError("not a TIFF header")
    offset = struct.unpack(order + "I", tiff[4:8])[0]
    count = struct.unpack(order + "H", tiff[offset:offset + 2])[0]
    tags = {}
    for i in range(count):
        tag, kind, n, raw = struct.unpack(order + "HHI4s", tiff[offset + 2 + 12 * i:offset + 14 + 12 * i])
        if kind == 3:
            tags[tag] = struct.unpack(order + "H", raw[:2])[0]
        elif kind == 4:
            tags[tag] = struct.unpack(order + "I", raw)[0]
        elif kind == 2:
            value = raw[:n] if n <= 4 else tiff[struct.unpack(order + "I", raw)[0]:][:n]
            tags[tag] = value.rstrip(b"\0").decode("ascii", "replace")
    return tags


def photo_exif_facts(data):
    """What the photo gates need to know about one file's bytes."""
    block = exif_block(data)
    tags = ifd0(block) if block else {}
    return {"jpeg": data[:2] == b"\xff\xd8", "png": data[:8] == b"\x89PNG\r\n\x1a\n",
            "exif": block is not None or b"Exif\0\0" in data, "orientation": tags.get(0x0112),
            "marker": EXIF_MARKER.encode() in data}


def _image_one(x, y):  # 480x640, Orientation 6: a red block near the top-left edge of the file
    if x < 120 and 100 <= y < 180:
        return b"\xdc\x28\x28"
    return bytes((30 + x * 60 // 480, 110 + y * 80 // 640, 150 - y * 60 // 640))


def _image_two(x, y):  # 640x480, Orientation 3: a blue block at the top of the file
    if 100 <= x < 220 and y < 120:
        return b"\x28\x50\xdc"
    return bytes((200 - x * 60 // 640, 120 + y * 60 // 480, 70 + x * 40 // 640))


PHOTO_SPECS = (
    (SYNTH + "-1.png", 480, 640, 6, _image_one,
     "Orientation 6 (rotate 90 degrees clockwise): shown upright, the red block sits near the top right of the crop."),
    (SYNTH + "-2.png", 640, 480, 3, _image_two,
     "Orientation 3 (rotate 180 degrees): shown upright, the blue block sits at the bottom right of the crop."),
)


def make_synthetic_photos(folder):
    """Two distinct generated pictures with synthetic EXIF, written with their SHA-256."""
    folder.mkdir(parents=True, exist_ok=True)
    made = []
    for name, width, height, orientation, pixel, note in PHOTO_SPECS:
        data = synthetic_png(width, height, pixel, tiff_exif(orientation, "%s %s" % (EXIF_MARKER, name)))
        path = folder / name
        path.write_bytes(data)
        made.append({"path": path, "name": name, "sha256": sha256(path), "orientation": orientation, "look_for": note})
    (folder / "SHA256SUMS").write_text("".join("%s  %s\n" % (m["sha256"], m["name"]) for m in made))
    return made


# ---- fixtures ------------------------------------------------------------------------------------
def parse_fixtures_txt(text):
    """FIXTURES.txt from make_fixtures.py: marker, the end day of sets A and S, SHA-256 per file."""
    m = re.search(r"set A ends (\d{4}-\d{2}-\d{2}), set S ends (\d{4}-\d{2}-\d{2})", text)
    return {"synthetic": FIXTURE_MARKER in text.split("\n", 1)[0],
            "a_end": date.fromisoformat(m.group(1)) if m else None,
            "s_end": date.fromisoformat(m.group(2)) if m else None,
            "sha256": dict((p, h) for h, p in re.findall(r"^([0-9a-f]{64})  (\S[^\n]*)$", text, re.M))}


def fixture_files():
    return ["whoop-A/" + n for n in WHOOP_FILES] + ["whoop-S/" + n for n in WHOOP_FILES] + ["bad.csv"]


def verify_fixtures(folder):
    """Refuse unless FIXTURES.txt marks the set synthetic and lists every file we push, unchanged."""
    folder = Path(folder)
    listing = folder / "FIXTURES.txt"
    if not listing.is_file():
        raise Refuse("--fixtures must be a folder made by make_fixtures.py (FIXTURES.txt is missing)")
    info = parse_fixtures_txt(listing.read_text(encoding="utf-8", errors="replace"))
    if not info["synthetic"]:
        raise Refuse("FIXTURES.txt does not carry the %r marker" % FIXTURE_MARKER)
    if not info["a_end"]:
        raise Refuse("FIXTURES.txt does not say which day set A ends on")
    for rel in fixture_files():
        if rel not in info["sha256"]:
            raise Refuse("FIXTURES.txt does not list %s" % rel)
        path = folder / rel
        if not path.is_file() or path.is_symlink():
            raise Refuse("%s is missing (or a link)" % rel)
        if sha256(path) != info["sha256"][rel]:
            raise Refuse("%s does not match its SHA-256 in FIXTURES.txt" % rel)
    info["listing_sha256"] = sha256(listing)
    return info


def expected_recovery(cycles_csv, day):
    """The recovery score of the newest cycle whose wake-up falls on [day] (the app's day rule)."""
    best = None
    with open(cycles_csv, newline="", encoding="utf-8") as f:
        for row in csv.DictReader(f):
            stamp = row.get("Wake onset") or row.get("Cycle start time") or ""
            score = (row.get("Recovery score %") or "").strip()
            if stamp[:10] == day.isoformat() and score:
                if best is None or row["Cycle start time"] > best["Cycle start time"]:
                    best = row
    return (int(float(best["Recovery score %"])), best["Cycle start time"]) if best else (None, None)


# ---- app data parsers ------------------------------------------------------------------------------
def _varint(data, pos):
    value = shift = 0
    while True:
        b = data[pos]
        pos += 1
        value |= (b & 0x7F) << shift
        if b < 0x80:
            return value, pos
        shift += 7


def datastore_keys(data):
    """Key names in a Preferences DataStore file (protobuf: repeated entry {1: key, 2: value})."""
    keys, pos = [], 0
    while pos < len(data):
        tag, pos = _varint(data, pos)
        if tag != 0x0A:
            raise ValueError("unexpected protobuf field %d" % tag)
        length, pos = _varint(data, pos)
        entry, pos = data[pos:pos + length], pos + length
        p = 0
        while p < len(entry):
            t, p = _varint(entry, p)
            if t & 7 == 2:
                n, p = _varint(entry, p)
                if t >> 3 == 1:
                    keys.append(entry[p:p + n].decode("utf-8"))
                p += n
            elif t & 7 == 0:
                _, p = _varint(entry, p)
            elif t & 7 == 5:
                p += 4
            elif t & 7 == 1:
                p += 8
            else:
                raise ValueError("unexpected wire type")
    return keys


def shared_pref_names(xml):
    return re.findall(r'<(?:string|int|long|boolean|float|set)\s+name="([^"]*)"', xml.decode("utf-8", "replace"))


def work_data(blob):
    """WorkManager's serialized input Data (format 0xABEF v1) as a dict of scalar values."""
    if not blob or blob[:2] != b"\xab\xef":
        return {}
    out, pos = {}, 8
    count = struct.unpack(">i", blob[4:8])[0]
    sizes = {1: ">?", 2: ">b", 3: ">i", 4: ">q", 5: ">f", 6: ">d"}

    def utf(p):
        n = struct.unpack(">H", blob[p:p + 2])[0]
        return blob[p + 2:p + 2 + n].decode("utf-8", "replace"), p + 2 + n
    for _ in range(count):
        kind = blob[pos]
        pos += 1
        if kind == 0:
            value = None
        elif kind in sizes:
            fmt = sizes[kind]
            value = struct.unpack(fmt, blob[pos:pos + struct.calcsize(fmt)])[0]
            pos += struct.calcsize(fmt)
        elif kind == 7:
            value, pos = utf(pos)
        else:
            out["_unparsed"] = True
            break
        key, pos = utf(pos)
        out[key] = value
    return out


def parse_nodes(xml):
    nodes = []
    for m in re.finditer(r"<node ([^>]*?)/?>", xml):
        a = dict(re.findall(r'([\w-]+)="([^"]*)"', m.group(1)))
        b = [int(v) for v in re.findall(r"-?\d+", a.get("bounds", "[0,0][0,0]"))]
        nodes.append({
            "text": html.unescape(a.get("text", "")), "desc": html.unescape(a.get("content-desc", "")),
            "rid": a.get("resource-id", ""), "cls": a.get("class", ""), "pkg": a.get("package", ""),
            "bounds": b if len(b) == 4 else [0, 0, 0, 0],
            "clickable": a.get("clickable") == "true", "checkable": a.get("checkable") == "true",
            "checked": a.get("checked") == "true", "enabled": a.get("enabled") == "true",
            "selected": a.get("selected") == "true", "focused": a.get("focused") == "true",
        })
    return nodes


def area(n):
    x1, y1, x2, y2 = n["bounds"]
    return max(0, x2 - x1) * max(0, y2 - y1)


def contains(outer, inner):
    a, b = outer["bounds"], inner["bounds"]
    return a[0] <= b[0] and a[1] <= b[1] and a[2] >= b[2] and a[3] >= b[3]


def matches(value, label):
    if not value:
        return False
    if label.startswith("~"):
        return label[1:] in value
    return value == label


def center(n):
    x1, y1, x2, y2 = n["bounds"]
    return (x1 + x2) // 2, (y1 + y2) // 2


def nav_state(nodes):
    """The tab navigation: {'selected': tab, 'items': {tab: label node}, 'layout': 'bar' or 'rail'},
    or None when it is hidden (pushed pages have none). The selected item is a selected node around
    exactly one tab label; the other items are the tab labels in its row (bottom bar) or column
    (navigation rail, from 600 dp wide). Titles that repeat a tab name lie outside that band."""
    labels = [n for n in nodes if n["pkg"] == PKG and n["text"] in TABS and area(n)]
    boxes = [n for n in nodes if n["pkg"] == PKG and n["selected"] and any(contains(n, l) for l in labels)]
    for box in sorted(boxes, key=area):
        inside = [l for l in labels if contains(box, l)]
        if len(inside) != 1:
            continue
        x1, y1, x2, y2 = box["bounds"]
        rx, ry = center(inside[0])
        for layout in ("bar", "rail"):
            items = {}
            for l in labels:
                cx, cy = center(l)
                if not (y1 <= cy <= y2 if layout == "bar" else x1 <= cx <= x2):
                    continue
                dist = abs(cy - ry) if layout == "bar" else abs(cx - rx)
                if l["text"] not in items or dist < items[l["text"]][0]:
                    items[l["text"]] = (dist, l)
            if set(items) == set(TABS):
                return {"selected": inside[0]["text"], "items": {k: v[1] for k, v in items.items()}, "layout": layout}
    return None


def app_extent(nodes):
    """The box around every com.spartan node (its window as laid out), or None."""
    boxes = [n["bounds"] for n in nodes if n["pkg"] == PKG and area(n)]
    if not boxes:
        return None
    return [min(b[0] for b in boxes), min(b[1] for b in boxes), max(b[2] for b in boxes), max(b[3] for b in boxes)]


def is_landscape(width, height):
    return width > height


def picker_contents(nodes, driver_labels):
    """What the system photo picker lists, against the labels of the driver's own pictures.
    Media items (local or cloud, any type) carry a "... taken on ..." description and a
    thumbnail. only_driver_pictures: exactly the driver's pictures are listed. foreign_media:
    something else is (an item with another label, or more items or thumbnails than the driver's).
    Texts besides the items and PICKER_TEXTS are counted as unknown."""
    picker = [n for n in nodes if n["pkg"] in PICKER_PKGS]
    items = sorted(plain_spaces(n["desc"]) for n in picker if " taken on " in n["desc"])
    thumbnails = len([n for n in picker if n["rid"].endswith("/icon_thumbnail")])
    want = sorted(plain_spaces(x) for x in driver_labels)
    known = PICKER_TEXTS | set(want)
    unknown = [v for n in picker for v in (n["text"], n["desc"]) if v and plain_spaces(v) not in known]
    return {"items": len(items), "thumbnails": thumbnails, "unknown_texts": len(unknown),
            "only_driver_pictures": bool(want) and items == want and thumbnails == len(want),
            "foreign_media": any(x not in want for x in items) or len(items) > len(want) or thumbnails > len(want)}


def spartan_notification_records(dump):
    """The NotificationRecord blocks of a `dumpsys notification p com.spartan` dump. The package
    filter still prints global sections (listeners, assistants, condition providers) naming other
    apps; they are dropped, and any record that is not com.spartan's stops the read."""
    if "(filtered to '%s')" % PKG not in dump.split("\n", 1)[0]:
        raise Fail("the notification dump is not filtered to %s; refusing to read it" % PKG)
    m = re.search(r"^  Notification List:\n(.*?)(?=^  \S)", dump, re.S | re.M)
    blocks = []
    for block in re.split(r"\n(?=\s*NotificationRecord\()", m.group(1) if m else ""):
        if "NotificationRecord(" not in block:
            continue
        if "pkg=%s " % PKG not in block.strip().split("\n", 1)[0]:
            raise Fail("the filtered notification dump held another package's record; refusing to read it")
        blocks.append(block.rstrip())
    return blocks


def parse_notification(block):
    head = block.strip().split("\n", 1)[0]
    i = re.search(r"\bid=(-?\d+)", head)
    w = re.search(r"\bwhen=(\d+)", block)
    t = re.search(r"android\.title=String \((.*?)\)\n", block + "\n")
    x = re.search(r"android\.text=String \((.*?)\)\n", block + "\n")
    return {"id": int(i.group(1)) if i else None, "title": t.group(1) if t else None,
            "text": x.group(1) if x else None, "when": int(w.group(1)) if w else None}


EVENT_LINE = re.compile(r"^\s*(\d+\.\d+)\s+\d+\s+\d+\s+[VDIWEF]\s+(\w+)\s*:\s*\[(.*)\]\s*$")


def spartan_events(log, since_epoch=0.0):
    """Events-log lines about com.spartan (notification and crash tags only) at or after since_epoch."""
    keep = []
    for line in log.splitlines():
        m = EVENT_LINE.match(line)
        if not m or m.group(2) not in EVENT_TAGS or float(m.group(1)) < since_epoch:
            continue
        fields = m.group(3).split(",")
        if PKG not in fields:
            continue
        keep.append({"t": float(m.group(1)), "tag": m.group(2), "fields": fields[:6] + fields[-1:]})
    return keep


def offline(state):
    """A network_state() read back with airplane mode on and no default network left."""
    return state.get("airplane_mode_on") == "1" and state.get("default_network") == "none"


def snapshot_differences(before, after):
    """What differs between two Device.snapshot() reads. The clock only has to be within 3 s of
    the host (restore syncs it to the host); the zone's name is not repeated."""
    diffs = []
    for key, was in before.items():
        now = after.get(key)
        if key == "clock_offset_s":
            if now is None or abs(now) > 3:
                diffs.append("the clock is %s s off the host" % ("?" if now is None else "%+d" % now))
        elif now != was:
            diffs.append("the time zone differs" if key == "tz" else "%s: %r before, %r now" % (key, was, now))
    return diffs


# ---- the device ------------------------------------------------------------------------------------
GUARD_PROPS = ("ro.boot.qemu", "ro.kernel.qemu", "ro.boot.qemu.avd_name", "ro.kernel.qemu.avd_name",
               "ro.build.fingerprint", "ro.build.type", "ro.build.version.release", "ro.build.version.sdk",
               "ro.product.model", "persist.sys.locale", "ro.product.locale")


class Device:
    SETTINGS = (
        ("global", "window_animation_scale"), ("global", "transition_animation_scale"),
        ("global", "animator_duration_scale"), ("system", "font_scale"),
        ("system", "accelerometer_rotation"), ("system", "user_rotation"),
        ("global", "auto_time"), ("global", "auto_time_zone"),
    )

    def __init__(self, serial, out):
        if not re.fullmatch(r"emulator-\d+", serial or ""):
            raise WrongTarget("%r is not an emulator serial; this driver never targets a physical device" % serial)
        self.serial = serial
        self.out = Path(out)
        self.out.mkdir(parents=True, exist_ok=True)
        self.w, self.h = 1080, 2400
        self.props = {}
        self.trusted = False
        self.skipped_shots = []

    # ---- adb ---------------------------------------------------------------------------------
    def _run(self, args, timeout):
        try:
            return subprocess.run([ADB, "-s", self.serial, *args], capture_output=True, timeout=timeout)
        except subprocess.TimeoutExpired:
            raise Fail("adb %s timed out after %ss" % (args[0], timeout))

    def adb(self, *args, check=True, timeout=180, binary=False):
        if not self.trusted:  # nothing runs; restore() checks again before its next step
            raise Fail("refusing adb %s before %s passed the emulator check" % (args[0], self.serial))
        r = self._run(args, timeout)
        if check and r.returncode != 0:
            raise Fail("adb %s -> %d: %s" % (" ".join(args)[:160], r.returncode, r.stderr.decode(errors="replace")[:300]))
        return r.stdout if binary else r.stdout.decode(errors="replace")

    def sh(self, cmd, check=True, timeout=180):
        return self.adb("shell", cmd, check=check, timeout=timeout)

    def guard(self):
        """Read the target's properties and stop unless it is the isolated emulator. A target
        that does not answer raises Fail (nothing is trusted, so nothing else can run); one that
        answers with another identity raises WrongTarget."""
        self.trusted = False
        r = self._run(("shell", "getprop"), 60)
        found = dict(re.findall(r"^\[([^\]]+)\]: \[(.*)\]\s*$", r.stdout.decode(errors="replace"), re.M))
        if r.returncode != 0 or not found:
            raise Fail("%s did not answer the property read (adb exit %d)" % (self.serial, r.returncode))
        p = {k: found.get(k, "") for k in GUARD_PROPS}
        avd = p["ro.boot.qemu.avd_name"] or p["ro.kernel.qemu.avd_name"]
        if "1" not in (p["ro.boot.qemu"], p["ro.kernel.qemu"]) or not avd or avd not in ALLOWED_AVDS:
            raise WrongTarget("%s is not the isolated emulator %s (qemu=%r/%r, avd=%r)" % (
                self.serial, sorted(ALLOWED_AVDS), p["ro.boot.qemu"], p["ro.kernel.qemu"], avd))
        locale = p["persist.sys.locale"] or p["ro.product.locale"]
        if not locale.lower().startswith("en"):
            raise WrongTarget("the driver matches English UI text; %s uses locale %r" % (self.serial, locale))
        self.props = p
        self.trusted = True
        self.refresh_size()
        return p

    def sdk(self):
        return int(self.props.get("ro.build.version.sdk") or 0)

    def is_root(self):
        return self.sh("id -u", check=False).strip() == "0"

    def _restart_adbd(self, verb, want_root):
        try:
            self.adb(verb, check=False, timeout=60)
        finally:  # adbd may restart even when the call timed out
            self.trusted = False  # only wait-for-device, id -u and getprop until the check passes again
        end = time.time() + 60
        while time.time() < end:
            time.sleep(1.5)
            self._run(("wait-for-device",), 60)
            r = self._run(("shell", "id -u"), 30)
            if r.returncode == 0 and (r.stdout.decode().strip() == "0") == want_root:
                self.guard()
                return
        self.guard()
        raise Fail("adb %s did not take effect" % verb)

    def root(self):
        """Root adbd (userdebug/eng images) to read the app's private files."""
        if not self.is_root():
            self._restart_adbd("root", True)
        if not self.is_root():
            raise Fail("adb root is unavailable on this image")

    def unroot(self):
        if self.is_root():
            self._restart_adbd("unroot", False)

    def refresh_size(self):
        sizes = re.findall(r"(\d+)x(\d+)", self.sh("wm size", check=False))
        if sizes:
            self.w, self.h = map(int, sizes[-1])
        if self.sh("settings get system user_rotation", check=False).strip() in ("1", "3") and self.w < self.h:
            self.w, self.h = self.h, self.w

    # ---- UI ----------------------------------------------------------------------------------
    def dump(self):
        for _ in range(4):
            out = self.adb("exec-out", "uiautomator dump /dev/tty", check=False, timeout=60)
            if "<hierarchy" in out:
                return parse_nodes(out)
            time.sleep(1)
        raise Fail("uiautomator dump failed")

    @staticmethod
    def texts(nodes, pkgs=(PKG,)):
        seen = []
        for n in nodes:
            if n["pkg"] not in pkgs:
                continue
            for v in (n["text"], n["desc"]):
                if v and v not in seen:
                    seen.append(v)
        return seen

    def find(self, label, nodes=None, pkgs=(PKG,), text_only=False):
        for n in nodes if nodes is not None else self.dump():
            if n["pkg"] not in pkgs or not area(n):
                continue
            if matches(n["text"], label) or (not text_only and matches(n["desc"], label)):
                return n
        return None

    def wait_for(self, label, timeout=12.0, pkgs=(PKG,), text_only=False):
        end = time.time() + timeout
        while True:
            nodes = self.dump()
            n = self.find(label, nodes, pkgs, text_only)
            if n:
                return n
            if time.time() > end:
                shown = self.texts(nodes) if self.focused() == PKG else ["(%s is not in front)" % PKG]
                raise Fail("not found: %r; on screen: %s" % (label, shown[:30]))
            time.sleep(0.8)

    def focused(self):
        out = self.sh("dumpsys window | grep -E 'mCurrentFocus'", check=False)
        m = re.search(r"mCurrentFocus=Window\{\S+ \S+ ([\w.]+)/", out)
        return m.group(1) if m else "(no app window)"

    def wait_focus(self, pkgs, timeout=15.0):
        end = time.time() + timeout
        while self.focused() not in pkgs:
            if time.time() > end:
                raise Fail("focus %r is not one of %s" % (self.focused(), pkgs))
            time.sleep(0.8)
        time.sleep(1.2)

    def tap_node(self, n, wait=1.2):
        x1, y1, x2, y2 = n["bounds"]
        self.sh("input tap %d %d" % ((x1 + x2) // 2, (y1 + y2) // 2))
        time.sleep(wait)

    def tap(self, label, wait=1.2, timeout=12.0, pkgs=(PKG,), text_only=False):
        """Tap a node by visible text/description; never outside [pkgs]."""
        n = self.wait_for(label, timeout, pkgs, text_only)
        self.tap_node(n, wait)
        return n

    def swipe_up(self, frac=0.42):
        x = self.w // 2
        self.sh("input swipe %d %d %d %d 400" % (x, int(self.h * 0.74), x, int(self.h * (0.74 - frac))))
        time.sleep(0.9)

    def swipe_down(self, frac=0.42):
        x = self.w // 2
        self.sh("input swipe %d %d %d %d 400" % (x, int(self.h * 0.30), x, int(self.h * (0.30 + frac))))
        time.sleep(0.9)

    def to_top(self, n=8):
        self.require_spartan()
        for _ in range(n):
            self.swipe_down(0.55)

    def scroll_to(self, label, max_swipes=14, pkgs=(PKG,), text_only=False):
        """Swipe until the node is comfortably on screen, or the list stops moving with it visible."""
        prev = None
        for _ in range(max_swipes):
            if pkgs == (PKG,):
                self.require_spartan()
            nodes = self.dump()
            n = self.find(label, nodes, pkgs, text_only)
            if n and n["bounds"][3] < self.h * 0.72:
                return n
            sig = [(x["text"], x["desc"], tuple(x["bounds"])) for x in nodes]
            if n and sig == prev:
                return n
            prev = sig
            self.swipe_up()
        raise Fail("could not scroll to %r" % label)

    def shot(self, name, allow=(PKG,)):
        """Screenshot only while an allowed package is in front."""
        front = self.focused()
        if front not in allow:
            self.skipped_shots.append(name)
            return None
        png = self.adb("exec-out", "screencap -p", binary=True)
        (self.out / (name + ".png")).write_bytes(png)
        return name + ".png"

    def capture_scrolled(self, name, max_pages=16):
        """Screenshot every page down to the bottom; return every Spartan text seen, in order."""
        self.to_top()
        seen, prev = [], None
        for i in range(max_pages):
            self.require_spartan()
            nodes = self.dump()
            t = self.texts(nodes)
            self.shot("%s-%02d" % (name, i))
            seen += [x for x in t if x not in seen]
            if t == prev:
                break
            prev = t
            self.swipe_up(0.5)
        self.write(name + ".txt", "\n".join(seen) + "\n")
        return seen

    def nav(self, nodes=None):
        return nav_state(nodes if nodes is not None else self.dump())

    def tab(self, name):
        """Select a top-level tab (backing out of sub-screens) and prove it is the selected one."""
        for _ in range(6):
            self.require_spartan()
            nav = self.nav()
            if nav is None:
                self.sh("input keyevent KEYCODE_BACK")
                time.sleep(1.2)
                continue
            if nav["selected"] != name:
                self.tap_node(nav["items"][name], 1.8)
                nav = self.nav()
            if nav and nav["selected"] == name:
                return
        raise Fail("could not select the %s tab" % name)

    def launch(self, wait=2.5):
        self.sh("am start -W -n " + ACTIVITY, check=False)
        time.sleep(wait)

    def resume_task(self, timeout=15.0):
        """Bring the existing task back (restores saved state after process death)."""
        self.sh("am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n " + ACTIVITY, check=False)
        end = time.time() + timeout
        while self.focused() != PKG and time.time() < end:
            time.sleep(1)
        time.sleep(2)

    def require_spartan(self):
        f = self.focused()
        if f != PKG:
            raise Fail("focus is %r, not %s" % (f, PKG))

    def home(self):
        self.sh("input keyevent KEYCODE_HOME")
        time.sleep(1)

    def write(self, name, data):
        """Write the whole file or leave an earlier one as it was: summary.json is rewritten as the run goes."""
        path = self.out / name
        tmp = self.out / (name + ".tmp")
        try:
            if isinstance(data, bytes):
                tmp.write_bytes(data)
            else:
                tmp.write_text(scrub(data if isinstance(data, str) else json.dumps(data, indent=1, default=str)))
            os.replace(tmp, path)
        finally:  # after the replace there is nothing left to remove
            tmp.unlink(missing_ok=True)
        return path

    # ---- app install and identity ------------------------------------------------------------
    def install(self, apk, replace=False):
        # --no-incremental: an .idsig next to the APK would otherwise stream it lazily over adb,
        # and the adbd restarts that adb root needs would cut that stream.
        out = self.adb("install", "--no-incremental", "-t", *(["-r"] if replace else []), str(apk), timeout=300)
        if "Success" not in out:
            raise Fail("install failed: %s" % out.strip()[-300:])

    def fresh_install(self, apk):
        """Uninstall, clear the logs (an earlier scenario that moved the clock forward leaves
        events stamped in the future), then install."""
        self.adb("uninstall", PKG, check=False)
        for buffer in ("main", "crash", "events"):
            self.adb("logcat", "-b", buffer, "-c", check=False)
        self.install(apk)

    def installed_sha256(self):
        path = self.sh("pm path " + PKG).strip().splitlines()[0].split(":", 1)[1]
        return self.sh("sha256sum " + shlex.quote(path)).split()[0]

    def app_uid(self):
        m = re.search(r"uid:(\d+)", self.sh("pm list packages -U " + PKG, check=False))
        return int(m.group(1)) if m else None

    def grant_notifications(self, grant=True):
        self.sh("pm %s %s android.permission.POST_NOTIFICATIONS" % ("grant" if grant else "revoke", PKG))

    def package_info(self):
        d = self.sh("dumpsys package " + PKG, check=False)
        info = {}
        for key, pat in (("versionCode", r"versionCode=(\d+)"), ("versionName", r"versionName=(\S+)"),
                         ("minSdk", r"minSdk=(\d+)"), ("targetSdk", r"targetSdk=(\d+)"),
                         ("firstInstallTime", r"firstInstallTime=([\d-]+ [\d:]+)"),
                         ("lastUpdateTime", r"lastUpdateTime=([\d-]+ [\d:]+)"), ("pkgFlags", r"pkgFlags=\[ ([^\]]*)\]")):
            m = re.search(pat, d)
            if m:
                info[key] = m.group(1).strip()
        info["notifications"] = re.findall(r"android.permission.POST_NOTIFICATIONS: granted=(\w+)", d)
        info["debuggable"] = "DEBUGGABLE" in info.get("pkgFlags", "")
        # For the evidence, only com.spartan's own package record: other sections (Queries) name
        # other installed apps.
        m = re.search(r"^Packages:\n(.*?)(?=^\S|\Z)", d, re.S | re.M)
        return info, ("Packages:\n" + m.group(1)) if m else ""

    def crashes(self):
        """com.spartan's crash-log lines (its own uid), its crash/ANR exit records and its
        am_crash/am_anr events (an ANR the process survives leaves only the event). Every scenario
        that calls this installed the app afresh, which cleared the log buffers."""
        found = []
        uid = self.app_uid()
        if uid:
            log = self.adb("logcat", "-d", "-b", "crash", "--uid=%d" % uid, check=False)
            found += [l for l in log.splitlines() if l.strip() and not l.startswith("--------- ")]
        info = self.sh("dumpsys activity exit-info " + PKG, check=False)
        for block in re.split(r"\n(?=\s*ApplicationExitInfo #)", info):
            m = re.search(r"reason=(\d+) \(([^)]*)\)", block)
            if m and m.group(1) in ("4", "5", "6"):
                when = re.search(r"timestamp=(\S+ \S+)", block)
                found.append("exit-info: %s at %s" % (m.group(2), when.group(1) if when else "?"))
        found += ["event %s: [%s]" % (e["tag"], ",".join(e["fields"])) for e in self.events()
                  if e["tag"] in ("am_crash", "am_anr")]
        return found

    # ---- app files (root) --------------------------------------------------------------------
    @staticmethod
    def app_path(rel=""):
        return "/data/data/%s/%s" % (PKG, rel)

    def app_files(self):
        self.root()
        base = self.app_path()
        out = self.sh("find %s -type f 2>/dev/null | sort" % shlex.quote(base), check=False)
        return [l[len(base):] for l in out.splitlines() if l.startswith(base)]

    def read_app_file(self, rel):
        self.root()
        path = shlex.quote(self.app_path(rel))
        if self.sh("[ -f %s ] && echo yes" % path, check=False).strip() != "yes":
            return None
        return self.adb("exec-out", "cat " + path, binary=True)

    def app_tar(self, rel_dir, pattern, dest):
        """One tar stream (root) so a database and its -wal/-shm come from one moment."""
        self.root()
        data = self.adb("exec-out", "cd %s && tar -cf - %s" % (shlex.quote(self.app_path(rel_dir)), pattern),
                        binary=True, check=False)
        try:
            with tarfile.open(fileobj=io.BytesIO(data)) as tf:
                names = [m.name for m in tf.getmembers() if m.isfile()]
        except tarfile.TarError:
            names = []
        if not names:
            return None
        dest.write_bytes(data)
        return names

    def snapshot_db(self, label, rel_dir, db_name, query, attempts=3):
        """Copy a live database (with -wal/-shm) into the evidence folder and query a scratch copy.
        A torn copy fails integrity_check and is taken again; a failure never reads as empty."""
        folder = self.out / "db"
        folder.mkdir(exist_ok=True)
        last = None
        for i in range(attempts):
            tar = folder / ("%s-%s%s.tar" % (db_name, label, "-retry%d" % i if i else ""))
            if self.app_tar(rel_dir, db_name + "*", tar) is None:
                raise Fail("%s/%s is missing" % (rel_dir, db_name))
            try:
                return query_db_copy(tar, db_name, query), {"file": "db/" + tar.name, "sha256": sha256(tar)}
            except (sqlite3.DatabaseError, Fail) as e:
                last = e
                time.sleep(1)
        raise Fail("no consistent copy of %s: %s" % (db_name, last))

    def work_rows(self, label):
        """Every WorkManager row whose input names a reminder, with its decoded input."""
        def query(con):
            cols = [r[1] for r in con.execute("pragma table_info(workspec)")]
            want = [c for c in ("id", "state", "worker_class_name", "initial_delay", "interval_duration",
                                "last_enqueue_time", "period_count", "run_attempt_count", "generation",
                                "next_schedule_time_override", "input") if c in cols]
            id_cols = [r[1] for r in con.execute("pragma table_info(SystemIdInfo)")]
            names = {}
            for name, wid in con.execute("select name, work_spec_id from WorkName"):
                names.setdefault(wid, []).append(name)
            rows = []
            for r in con.execute("select %s from workspec" % ",".join(want)):
                rec = dict(zip(want, r))
                blob = rec.pop("input", b"") or b""
                if b"reminder_id" not in blob:
                    continue
                rec["state_name"] = WORK_STATES.get(rec.get("state"), "?")
                rec["input"] = {k: v for k, v in work_data(blob).items() if k != "body"}
                rec["input_keys"] = [k for k in ("reminder_id", "hour", "minute", "due_epoch_day") if k.encode() in blob]
                rec["unique_names"] = names.get(rec["id"], [])
                if "generation" in id_cols:
                    hit = con.execute("select system_id from SystemIdInfo where work_spec_id=? and generation=?",
                                      (rec["id"], rec.get("generation", 0))).fetchone()
                else:
                    hit = con.execute("select system_id from SystemIdInfo where work_spec_id=?", (rec["id"],)).fetchone()
                rec["system_id"] = hit[0] if hit else None
                if rec.get("interval_duration"):
                    rec["next_run_ms"] = next_run_ms(rec)
                rows.append(rec)
            return rows
        rows, copy = self.snapshot_db(label, "no_backup", "androidx.work.workdb", query)
        self.write("workdb-%s.json" % label, {"copy": copy, "rows": rows})
        return rows

    def reminder_job(self, label, reminder_id="exercise"):
        """The one live (ENQUEUED or RUNNING) periodic job for a user reminder."""
        rows = self.work_rows(label)
        live = [r for r in rows if r.get("state") in LIVE_WORK and r.get("interval_duration")
                and (r["input"].get("reminder_id") == reminder_id or reminder_id in r["unique_names"])]
        if len(live) != 1:
            raise Fail("expected one live %r reminder job, found %d (rows: %s)" % (
                reminder_id, len(live), [(r["state_name"], r["unique_names"]) for r in rows]))
        return live[0]

    def table_counts(self, label):
        def query(con):
            names = [r[0] for r in con.execute("select name from sqlite_master where type='table' order by name")]
            counts = {n: con.execute('select count(*) from "%s"' % n.replace('"', '""')).fetchone()[0] for n in names}
            audit = []
            if "audit_events" in names:
                cols = [r[1] for r in con.execute("pragma table_info(audit_events)")]
                pick = [c for c in ("category", "action") if c in cols]
                if pick:
                    audit = [list(r) for r in con.execute("select %s from audit_events" % ",".join(pick))]
            return {"counts": counts, "audit": audit}
        result, copy = self.snapshot_db(label, "databases", "spartan.db", query)
        result["copy"] = copy
        return result

    def force_job(self, system_id):
        """Run WorkManager's job now. From API 34 WorkManager uses its own JobScheduler namespace."""
        ns = "-n androidx.work.systemjobscheduler " if self.sdk() >= 34 else ""
        out = self.sh("cmd jobscheduler run -f %s%s %s 2>&1" % (ns, PKG, int(system_id)), check=False).strip()
        if "Running job" not in out:
            raise Fail("could not force job %s: %s" % (system_id, out[:300]))
        return out

    # ---- notifications and events ------------------------------------------------------------
    def notification_records(self):
        return spartan_notification_records(self.sh("dumpsys notification --noredact p " + PKG, check=False))

    def notifications_from_app(self, title=None):
        recs = [parse_notification(b) for b in self.notification_records()]
        return [r for r in recs if title is None or r["title"] == title]

    def save_notifications(self, label):
        blocks = self.notification_records()
        self.write("notifications-%s.txt" % label, "\n".join(blocks) + "\n")
        return [parse_notification(b) for b in blocks]

    def wait_notification(self, title, newer_than_ms, timeout):
        end = time.time() + timeout
        while time.time() < end:
            hit = [n for n in self.notifications_from_app(title) if (n["when"] or 0) > newer_than_ms]
            if hit:
                return hit[0]
            time.sleep(5)
        return None

    def events(self, since_epoch=0.0):
        return spartan_events(self.adb("logcat", "-b", "events", "-d", "-v", "epoch", check=False), since_epoch)

    # ---- clock -------------------------------------------------------------------------------
    def zone(self):
        return ZoneInfo(self.sh("getprop persist.sys.timezone").strip() or "UTC")

    def set_zone(self, name):
        self.sh("settings put global auto_time_zone 0")
        self.sh("cmd alarm set-timezone " + shlex.quote(name))
        if self.sh("getprop persist.sys.timezone").strip() != name:
            raise Fail("time zone did not change to %s" % name)

    def epoch(self):
        return int(self.sh("date +%s").strip())

    def local_date(self):
        return date.fromisoformat(self.sh("date +%Y-%m-%d").strip())

    def wait_until(self, epoch_s, poll=5, longest=1800):
        """Wait for the emulator clock to reach epoch_s; never longer than [longest] seconds."""
        left = epoch_s - self.epoch()
        if left > longest:
            raise Fail("refusing to wait %d s for the emulator clock" % left)
        end = time.time() + max(left, 0) + 120
        while self.epoch() < epoch_s:
            if time.time() > end:
                raise Fail("the emulator clock did not reach %d" % epoch_s)
            time.sleep(poll)

    def set_clock_utc(self, epoch_s):
        """Set the wall clock (root). Elapsed time, which JobScheduler counts, is unchanged."""
        self.root()
        self.sh("date -u " + time.strftime("%m%d%H%M%Y.%S", time.gmtime(epoch_s)))
        if abs(self.epoch() - epoch_s) > 3:
            raise Fail("the emulator clock did not move to %d" % epoch_s)

    def sync_clock(self):
        if abs(self.epoch() - time.time()) > 2:
            self.root()
            self.sh("date -u " + time.strftime("%m%d%H%M%Y.%S", time.gmtime(time.time() + 0.5)))
        drift = self.epoch() - time.time()
        if abs(drift) > 3:
            raise Fail("emulator clock is %+.0f s off the host" % drift)

    # ---- shared storage ----------------------------------------------------------------------
    def media_scan(self, path):
        self.sh("am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d %s >/dev/null 2>&1"
                % shlex.quote("file://" + path), check=False)

    def media_rows(self, uri, where=None, columns=("_display_name", "relative_path")):
        """Rows of a media store table, as {column: text}."""
        cmd = "content query --uri %s --projection %s" % (uri, ":".join(columns))
        if where:
            cmd += " --where " + shlex.quote(where)
        split = re.compile(r", (?=(?:%s)=)" % "|".join(map(re.escape, columns)))
        rows = []
        for line in self.sh(cmd, check=False).splitlines():
            m = re.match(r"Row: \d+ (.*)$", line)
            if m:
                rows.append(dict(part.partition("=")[::2] for part in split.split(m.group(1))))
        return rows

    def driver_media_rows(self):
        return self.media_rows("content://media/external/file",
                               "_display_name LIKE '%s%%' OR relative_path LIKE '%%%s%%'" % (SYNTH, SYNTH))

    def push(self, local_path, remote):
        self.adb("push", str(local_path), remote)

    def cleanup_driver_files(self):
        """Delete everything the driver may have put in shared storage, also after an interrupted
        run, and drop it from the media store (a deleted file's row can outlive it)."""
        listing = "find %s 2>/dev/null; ls -d %s/%s-* %s 2>/dev/null" % (
            REMOTE_FIXTURES, REMOTE_PICTURES, SYNTH, " ".join(LEGACY_REMOTE))
        paths = [p for p in self.sh(listing, check=False).split("\n") if p.startswith("/sdcard/")]
        if paths:
            self.sh("rm -rf " + " ".join(shlex.quote(p) for p in paths))
            for p in sorted(paths, key=len, reverse=True):
                self.media_scan(p)
        for _ in range(3):
            rows = self.driver_media_rows()
            if not rows:
                break
            for r in rows:
                folder = r.get("relative_path", "NULL").strip("/")
                self.media_scan("/sdcard/%s%s" % (folder + "/" if folder not in ("", "NULL") else "", r.get("_display_name")))
            time.sleep(1.5)
        left = [p for p in self.sh(listing, check=False).split("\n") if p.startswith("/sdcard/")]
        rows = self.driver_media_rows()
        if left or rows:
            raise Fail("driver files still present: %s; media rows: %d" % (left, len(rows)))

    def other_pictures(self):
        return [r for r in self.media_rows(IMAGES) if not r.get("_display_name", "").startswith(SYNTH + "-")]

    # ---- settings snapshot and restore ---------------------------------------------------------
    def snapshot(self):
        s = {"%s/%s" % (ns, k): self.sh("settings get %s %s" % (ns, k), check=False).strip() for ns, k in self.SETTINGS}
        s["wm_size"] = self.sh("wm size", check=False)
        s["wm_density"] = self.sh("wm density", check=False)
        s["airplane"] = self.sh("settings get global airplane_mode_on", check=False).strip()
        s["wifi"] = self.sh("settings get global wifi_on", check=False).strip()
        s["mobile_data"] = self.sh("settings get global mobile_data", check=False).strip()
        s["tz"] = self.sh("getprop persist.sys.timezone", check=False).strip()
        s["root"] = self.is_root()
        s["battery_overridden"] = "UPDATES STOPPED" in self.sh("dumpsys battery", check=False)
        s["deviceidle_forced"] = "mForceIdle=true" in self.sh("dumpsys deviceidle", check=False)
        s["clock_offset_s"] = self.epoch() - round(time.time())
        return s

    def restore(self, s):
        """Put back what snapshot() saw, then read it back. Every step runs even when another fails;
        after an adbd restart that did not come back, each later step first repeats the emulator
        check and is skipped (an error) while the target does not answer. Returns the failures and
        every difference left. Raises WrongTarget, restoring nothing more, when the target answers
        as another device; its restore_errors holds what was found before that."""
        try:
            self.guard()
        except Fail as e:  # no answer: nothing can be restored now
            return ["the emulator did not answer the identity check: %s" % e]
        errors = []

        def step(name, fn):
            try:
                if not self.trusted:  # an earlier step's adbd restart did not come back
                    try:
                        self.guard()
                    except Fail as e:
                        errors.append("%s: skipped, %s" % (name, e))
                        return
                fn()
            except WrongTarget as e:  # another identity: stop here, keeping what was found so far
                e.restore_errors = errors + ["%s: stopped, %s" % (name, e)]
                raise
            except Exception as e:  # includes adb timeouts
                errors.append("%s: %s" % (name, e))

        step("shared storage", self.cleanup_driver_files)
        for ns, k in self.SETTINGS:
            v = s.get("%s/%s" % (ns, k), "null")
            step("%s/%s" % (ns, k), lambda ns=ns, k=k, v=v: self.sh(
                "settings delete %s %s" % (ns, k) if v in ("null", "") else "settings put %s %s %s" % (ns, k, shlex.quote(v))))
        size = re.findall(r"Override size: (\S+)", s["wm_size"])
        step("wm size", lambda: self.sh("wm size " + size[0] if size else "wm size reset"))
        density = re.findall(r"Override density: (\S+)", s["wm_density"])
        step("wm density", lambda: self.sh("wm density " + density[0] if density else "wm density reset"))
        step("airplane mode", lambda: self.airplane(s["airplane"] == "1"))
        step("wifi", lambda: self.sh("svc wifi %s" % ("enable" if s["wifi"] in ("1", "2") else "disable")))
        step("mobile data", lambda: self.sh("svc data %s" % ("enable" if s["mobile_data"] == "1" else "disable")))
        if s.get("tz"):
            step("time zone", lambda: self.sh("cmd alarm set-timezone " + shlex.quote(s["tz"])))
        if not s.get("deviceidle_forced"):
            step("deviceidle", lambda: self.sh("dumpsys deviceidle unforce"))
        if not s.get("battery_overridden"):
            step("battery", lambda: self.sh("dumpsys battery reset"))
        step("clock", self.sync_clock)
        if not s.get("root"):
            step("adb root", self.unroot)
        step("screen size", self.refresh_size)
        step("read-back", lambda: errors.extend(self.restore_left(s)))
        return errors

    def restore_left(self, s, wait=25):
        """Differences between the snapshot and the device now, after a restore. Radios and
        settings can take a few seconds to settle, so it reads again for up to [wait] seconds."""
        end = time.time() + wait
        while True:
            diffs = snapshot_differences(s, self.snapshot())
            if not diffs or time.time() > end:
                return ["not restored: " + x for x in diffs]
            time.sleep(2)

    def network_state(self):
        """Airplane mode, Wi-Fi and mobile-data settings, and the active default network ('none'
        when there is none). Only that one line of the connectivity dump is read."""
        state = {k: self.sh("settings get global " + k, check=False).strip()
                 for k in ("airplane_mode_on", "wifi_on", "mobile_data")}
        m = re.search(r"Active default network: (\S+)",
                      self.sh("dumpsys connectivity | grep 'Active default network'", check=False))
        state["default_network"] = m.group(1) if m else "unknown"
        return state

    def airplane(self, on):
        """Airplane mode on (Wi-Fi and mobile data off as well) or off, read back: on means
        airplane_mode_on is 1 and no default network is left. Returns the state read back."""
        self.sh("cmd connectivity airplane-mode " + ("enable" if on else "disable"), check=False)
        if on:
            self.sh("svc wifi disable", check=False)
            self.sh("svc data disable", check=False)
        end = time.time() + 20
        while True:
            time.sleep(1.5)
            state = self.network_state()
            if (offline(state) if on else state["airplane_mode_on"] == "0"):
                return state
            if time.time() > end:
                raise Fail("airplane mode did not turn %s: %s" % ("on" if on else "off", state))

    def rotate(self, rotation, shot):
        """Turn the display to user_rotation [rotation] (auto-rotate must be off) and wait up to
        10 s until com.spartan is laid out that way, then screenshot it. Returns (nodes, reached,
        screenshot size): reached means both the app's layout and the screenshot have the
        orientation asked for."""
        landscape = rotation in (1, 3)
        self.sh("settings put system user_rotation %d" % rotation)
        end = time.time() + 10
        while True:
            time.sleep(1.5)
            self.require_spartan()
            nodes = self.dump()
            box = app_extent(nodes)
            laid_out = box is not None and is_landscape(box[2] - box[0], box[3] - box[1]) == landscape
            if laid_out or time.time() > end:
                break
        self.refresh_size()
        name = self.shot(shot)
        size = png_size((self.out / name).read_bytes()) if name else None
        return nodes, laid_out and size is not None and is_landscape(*size) == landscape, size


def query_db_copy(tar_path, db_name, query):
    """Query a scratch copy of a database tar, so the evidence copy is never rewritten."""
    with tempfile.TemporaryDirectory(prefix="spartan-acc-db-") as tmp:
        with tarfile.open(tar_path) as tf:
            for m in tf.getmembers():
                if m.isfile() and "/" not in m.name and m.name.startswith(db_name):
                    (Path(tmp) / m.name).write_bytes(tf.extractfile(m).read())
        path = Path(tmp) / db_name
        if not path.is_file():
            raise Fail("%s is missing from %s" % (db_name, tar_path.name))
        con = sqlite3.connect(str(path))
        try:
            check = con.execute("pragma integrity_check").fetchone()[0]
            if check != "ok":
                raise Fail("copy of %s failed integrity_check: %s" % (db_name, check))
            return query(con)
        finally:
            con.close()


# ---- scenario helpers ----------------------------------------------------------------------------
SCENARIOS = {}


def scenario(name):
    def deco(f):
        SCENARIOS[name] = f
        return f
    return deco


def onboard_sample(d):
    d.launch()
    d.wait_for("~A plan for the day ahead", 25)
    d.tap_node(d.scroll_to("Explore a sample day", max_swipes=8), 2.5)
    finish_onboarding(d)


def finish_onboarding(d, timeout=40):
    """Accept optional onboarding steps until the tabs show."""
    end = time.time() + timeout
    while time.time() < end:
        d.require_spartan()
        nodes = d.dump()
        if d.nav(nodes):
            return
        for label in ("Skip", "Not now", "Continue", "Done", "Next"):
            n = d.find(label, nodes, text_only=True)
            if n:
                d.tap_node(n, 2)
                break
        else:
            time.sleep(1.5)
    raise Fail("onboarding did not finish")


def open_reminders(d):
    """You > Reminders; a no-op when that page is open."""
    nodes = d.dump()
    if d.find("Plan reminders", nodes, text_only=True) and not d.nav(nodes):
        return
    d.tab("You")
    d.to_top(3)
    d.tap_node(d.scroll_to("Reminders", text_only=True), 2)
    d.wait_for("Plan reminders", 10, text_only=True)


def open_privacy(d):
    if d.find("Export my data", text_only=True):
        return
    d.tab("You")
    d.to_top(3)
    d.tap_node(d.scroll_to("Privacy", text_only=True), 2)
    d.wait_for("Export my data", 10, text_only=True)


def saved_time(line):
    """("07:35", "every day") from a reminder's second line, "7:35 AM, every day" or "07:35, every day"."""
    m = re.fullmatch(r"(\d{1,2}):(\d\d)(?: ([AP]M))?, (.+)", plain_spaces(line))
    if not m:
        return None
    hour = int(m.group(1))
    if m.group(3):
        hour = hour % 12 + (12 if m.group(3) == "PM" else 0)
    return "%02d:%s" % (hour, m.group(2)), m.group(4)


def reminder_row(nodes, title):
    """One reminder's switch row: the checkable node around its title, and what its second line says is saved."""
    head = next((n for n in nodes if n["pkg"] == PKG and n["text"] == title and "TextView" in n["cls"]), None)
    row = head and next((n for n in nodes if n["pkg"] == PKG and n["checkable"] and contains(n, head)), None)
    if not row:
        return None
    saved = next((t for t in (saved_time(n["text"]) for n in nodes if contains(row, n)) if t), None)
    return {"switch": row, "saved": saved}


def reminder_state(d, title):
    """What the page shows as saved for one reminder: time, switch and days."""
    d.scroll_to(title, text_only=True)
    row = reminder_row(d.dump(), title)
    if not row or not row["saved"]:
        raise Fail("could not read the %r reminder row" % title)
    return {"time": row["saved"][0], "on": row["switch"]["checked"], "frequency": row["saved"][1]}


def reminders_snapshot(d):
    open_reminders(d)
    d.to_top(3)
    nodes = d.dump()
    head = d.find("Plan reminders", nodes, text_only=True)
    plan = next((n for n in nodes if n["checkable"] and head and contains(n, head)), None)
    snap = {"Plan reminders": plan["checked"] if plan else None}
    for title in REMINDER_TITLES:
        snap[title] = reminder_state(d, title)
    return snap


def turn_clock(d, hour, minute):
    """Press the hour, then the minute, on the 12-hour dial, which names every number for TalkBack."""
    for label in ("%d o'clock" % (hour % 12 or 12), "%d minutes" % minute):
        # The box above the dial carries the same words beside its digits.
        number = next((n for n in d.dump() if n["pkg"] == PKG and n["desc"] == label and not n["text"]), None)
        if not number:
            raise Fail("%r is not on the dial" % label)
        d.tap_node(number, 1)
    d.tap("PM" if hour >= 12 else "AM", 0.6, text_only=True)


def set_reminder(d, title, hour, minute):
    """Turn one reminder on, set its clock to hour:minute, then prove the page saved exactly that, with
    the days left at the default. The dial holds every fifth minute, so [minute] must be one."""
    open_reminders(d)
    d.to_top(3)
    d.scroll_to(title, text_only=True)
    row = reminder_row(d.dump(), title)
    if not row:
        raise Fail("the %r reminder row was not found" % title)
    if not row["switch"]["checked"]:
        d.tap_node(row["switch"], 1.5)
    nodes = d.dump()
    top = reminder_row(nodes, title)["switch"]["bounds"][3]
    change = [n for n in nodes if n["text"] == "Time" and n["bounds"][1] >= top]
    if not change:
        raise Fail("no Time row under %r" % title)
    d.tap_node(min(change, key=lambda n: n["bounds"][1]), 1.5)
    d.wait_for("Remind me at", 5, text_only=True)
    turn_clock(d, hour, minute)
    d.tap("Save", 1.5, text_only=True)
    want, state = "%02d:%02d" % (hour, minute), None
    for _ in range(5):
        state = reminder_state(d, title)
        if state["time"] == want and state["on"] and state["frequency"] == DEFAULT_FREQUENCY:
            break
        time.sleep(1)
    else:
        raise Fail("the page did not save %s at %s, on, %s; it shows %s" % (title, want, DEFAULT_FREQUENCY, state))
    d.write("reminder-%s-saved.json" % title.lower().replace(" ", "-"), state)
    return state


def today_signature(d, name):
    """The sample day's facts on Today: date, recovery, plan summary and each step with its minutes, in
    title order. The wording and order around them may change between builds; these may not."""
    d.tab("Today")
    d.to_top()
    sig, prev = {"date": None, "recovery": None, "plan_summary": None, "items": []}, None
    for i in range(16):
        d.require_spartan()
        nodes = d.dump()
        d.shot("%s-%02d" % (name, i))
        tv = [n["text"] for n in nodes if n["pkg"] == PKG and n["text"]]
        sig["date"] = sig["date"] or next((m.group(1) for m in map(HEADER.match, tv) if m), None)
        sig["recovery"] = sig["recovery"] or next((t for t in tv if re.fullmatch(r"\d{1,3}%", t)), None)
        sig["plan_summary"] = sig["plan_summary"] or next(
            (t.replace(" done", "") for t in tv if re.fullmatch(r"\d+ of \d+( done)? \u00b7 \d+ min", t)), None)
        for k in range(1, len(tv)):
            m = DURATION_LINE.match(tv[k])
            if m and [tv[k - 1], m.group(1)] not in sig["items"]:
                sig["items"].append([tv[k - 1], m.group(1)])
        more = next((n for n in nodes if n["pkg"] == PKG and re.fullmatch(r"Show \d+ more", n["text"])), None)
        if more:
            d.tap_node(more, 1.2)
            continue
        if tv == prev:
            break
        prev = tv
        d.swipe_up(0.5)
    sig["items"].sort()
    d.write(name + ".json", sig)
    return sig


def today_texts(d, name):
    d.tab("Today")
    return d.capture_scrolled(name)


def require_only_driver_pictures(d):
    others = d.other_pictures()
    if others:
        raise Refuse("the emulator's media store holds %d picture(s) the driver did not create, and the photo "
                     "picker would show them; use a clean emulator" % len(others))


def push_picture(d, photo):
    """Push one synthetic picture, make it the newest (touch before the scan) and wait for its row."""
    remote = "%s/%s" % (REMOTE_PICTURES, photo["name"])
    d.push(photo["path"], remote)
    time.sleep(1.1)  # a new whole second: each picture gets its own picker label
    d.sh("touch " + shlex.quote(remote))
    mtime = int(d.sh("stat -c %Y " + shlex.quote(remote)).strip())
    d.media_scan(remote)
    row = []
    for _ in range(40):  # the row exists from the push; wait until the scan has the touched time
        row = d.media_rows(IMAGES, "_display_name='%s'" % photo["name"], ("_display_name", "date_modified"))
        if row and row[0].get("date_modified") == str(mtime):
            break
        time.sleep(0.5)
    else:
        raise Fail("the media store did not take %s's new time: %s" % (photo["name"], row))
    return {"remote": remote, "mtime": mtime, "remote_sha256": d.sh("sha256sum " + shlex.quote(remote)).split()[0]}


def pick_picture(d, pushed, zone, shot_name):
    """In the photo picker, tap the driver's newest picture by its label (the picker shows no file
    names; the label carries the modification time the driver set). [pushed] is every picture the
    driver pushed in this scenario, newest last. The picker must list exactly those, by label and
    thumbnail count, before anything is captured: anything else (a cloud item, another app's
    picture) refuses the scenario. The screenshot is taken only when every text on the picker is
    one the driver knows, and is deleted again if a recheck finds anything else listed."""
    d.wait_focus(PICKER_PKGS)
    labels = [picker_label(p["mtime"], zone) for p in pushed]
    label = plain_spaces(labels[-1])
    seen = None
    for _ in range(10):  # the picker loads its items after it opens
        nodes = d.dump()
        seen = picker_contents(nodes, labels)
        if seen["only_driver_pictures"]:
            break
        time.sleep(1)
    else:
        raise Refuse("the photo picker does not list exactly the driver's %d picture(s) (items %d, thumbnails %d); "
                     "it may show cloud or other media, so nothing was captured" % (len(labels), seen["items"], seen["thumbnails"]))
    hit = next(n for n in nodes if n["pkg"] in PICKER_PKGS and plain_spaces(n["desc"]) == label)
    shot, unknown = None, seen["unknown_texts"]
    if not unknown:
        shot = d.shot(shot_name, allow=PICKER_PKGS)
        again = picker_contents(d.dump(), labels)  # anything that loaded while it was captured
        if shot and (again["foreign_media"] or again["unknown_texts"]):
            (d.out / shot).unlink()
            shot, unknown = None, again["unknown_texts"]
            if again["foreign_media"]:
                raise Refuse("the photo picker listed more than the driver's pictures while it was captured; "
                             "the screenshot was deleted")
    d.tap_node(hit, 3)
    return {"picker_label": label, "picked_by": "label", "items_in_picker": seen["items"],
            "screenshot": shot or ("withheld: %d text(s) on the picker the driver does not know" % unknown if unknown
                                   else "not taken: the picker was not in front")}


def crop_and_save(d, name):
    d.wait_focus((PKG,))
    d.wait_for("Choose your crop", 15, text_only=True)
    d.shot("crop-" + name)
    d.tap("Save photo", wait=3, text_only=True)
    d.wait_for("Change photo", 15, text_only=True)
    d.shot("saved-" + name)


def stored_photo(d, name):
    """The private profile folder after a save: entries, mode and the stored JPEG's EXIF facts."""
    d.root()
    folder = shlex.quote(d.app_path("files/profile"))
    entries = d.sh("ls -A %s 2>/dev/null" % folder, check=False).split()
    d.write("profile-dir-%s.txt" % name, d.sh("ls -la %s 2>&1" % folder, check=False))
    data = d.read_app_file("files/profile/profile.jpg") or b""
    if data:
        d.write("stored-profile-%s.jpg" % name, data)
    mode = d.sh("stat -c %%a %s/profile.jpg 2>/dev/null" % folder, check=False).strip()
    facts = photo_exif_facts(data)
    return {"entries": entries, "mode": mode, "bytes": len(data), "sha256": hashlib.sha256(data).hexdigest() if data else None,
            "jpeg": facts["jpeg"], "exif": facts["exif"], "marker": facts["marker"]}


def stored_photo_ok(s):
    """Exactly one file, profile.jpg, mode 0600, a JPEG with no EXIF block and no EXIF marker text."""
    return s["entries"] == ["profile.jpg"] and s["mode"] == "600" and s["jpeg"] and not s["exif"] and not s["marker"]


def open_about_you(d):
    """The sheet behind the first row of You, where the name and photo are."""
    d.tab("You")
    d.to_top(3)
    d.tap("Add your name", wait=2, text_only=True)


def add_photo(d, photo, name, zone, pushed_so_far, change=False):
    """Push [photo], pick it in the picker and save the crop. [pushed_so_far] holds this
    scenario's earlier pushes (the picker must list exactly those plus this one)."""
    pushed = push_picture(d, photo)
    pushed_so_far.append(pushed)
    open_about_you(d)
    d.tap("Change photo" if change else "Add photo", wait=3, text_only=True)
    picked = pick_picture(d, pushed_so_far, zone, "picker-" + name)
    crop_and_save(d, name)
    d.sh("input keyevent KEYCODE_BACK")  # the sheet stays open after a photo is saved
    time.sleep(1.2)
    return pushed, picked


def create_export(d):
    """Export my data writes cache/exports; leave the share sheet without sharing."""
    open_privacy(d)
    d.tap_node(d.scroll_to("Export my data", text_only=True), 2.5)
    d.wait_focus(SHARE_SHEET_PKGS, 10)
    d.sh("input keyevent KEYCODE_BACK")
    d.wait_focus((PKG,), 10)


def docs_open(d, *folders):
    """Document picker: roots drawer > device storage (filesystem-backed, sees adb-pushed folders
    without a media scan) > each folder in turn."""
    d.wait_focus(PICKER_PKGS)
    # The primary storage root is titled with the device name (the model name unless renamed).
    names = {d.props.get("ro.product.model", ""), d.sh("settings get global device_name", check=False).strip()} - {"", "null"}

    def leaf(n):
        return n["rid"].split("/")[-1]
    nodes = d.dump()
    roots = d.find("Show roots", nodes, pkgs=PICKER_PKGS)
    if roots:
        d.tap_node(roots, 1.5)
        nodes = d.dump()
    item = next((n for n in nodes if n["pkg"] in PICKER_PKGS and leaf(n) == "title" and n["text"] in names), None)
    if not item:
        raise Fail("the device storage root (titled one of %s) is not in the picker's roots" % sorted(names))
    d.tap_node(item, 2)
    for f in folders:
        item = None
        for _ in range(4):
            nodes = d.dump()
            item = next((n for n in nodes if n["pkg"] in PICKER_PKGS and leaf(n) == "title" and n["text"] == f), None)
            if item:
                break
            d.swipe_up(0.3)
        if not item:
            raise Fail("folder %r not found in the picker" % f)
        d.tap_node(item, 2)


def docs_pick(d, *names):
    """Pick one file with a tap, or several with a long-press then taps, then Select."""
    first = d.wait_for(names[0], 10, pkgs=PICKER_PKGS)
    if len(names) == 1:
        d.tap_node(first, 2.5)
    else:
        x1, y1, x2, y2 = first["bounds"]
        d.sh("input swipe %d %d %d %d 900" % ((x1 + x2) // 2, (y1 + y2) // 2, (x1 + x2) // 2, (y1 + y2) // 2))
        time.sleep(1)
        for n in names[1:]:
            d.tap(n, wait=1, pkgs=PICKER_PKGS)
    if d.focused() in PICKER_PKGS:
        sel = d.find("Select", pkgs=PICKER_PKGS)
        if sel:
            d.tap_node(sel, 2.5)
    d.wait_focus((PKG,), 20)


def visit_all(d, prefix):
    """Capture the Reminders page, then every tab. Returns pages and any capture failure."""
    seen, errors = {}, []
    try:
        open_reminders(d)
        seen["Reminders"] = len(d.capture_scrolled(prefix + "-reminders"))
    except Fail as e:
        errors.append("Reminders: %s" % e)
    for t in TABS:
        try:
            d.tab(t)
            seen[t] = len(d.capture_scrolled(prefix + "-" + t.lower()))
        except Fail as e:
            errors.append("%s: %s" % (t, e))
    return seen, errors


def captured(d, seen, errors, note):
    crashes = d.crashes()
    result = "FAIL" if crashes else ("ERROR" if errors else "CAPTURED")
    return {"result": result, "pages": seen, "capture_errors": errors, "crashes": crashes, "note": note}


def reminder_due_soon(d, zone, minutes=3):
    """The first fifth minute at least [minutes] from now on the emulator's clock, in [zone]: the dial has no others."""
    return next_fifth_minute(datetime.fromtimestamp(d.epoch() + minutes * 60, zone))


def next_fifth_minute(t):
    whole = t.replace(second=0, microsecond=0)
    whole += timedelta(minutes=1) if whole < t else timedelta(0)
    return whole + timedelta(minutes=-whole.minute % 5)


def exercise_posts(d, since_epoch):
    """notification_enqueue events for the Exercise reminder's notification id, stamped between
    since_epoch and the emulator's clock now (never one stamped in the future)."""
    nid = str(java_hash("exercise"))
    until = d.epoch() + 2
    return [e for e in d.events(since_epoch) if e["tag"] == "notification_enqueue" and e["fields"][3:4] == [nid]
            and e["t"] <= until]


def second_run(d, zone, hour, minute, first_when_ms, res):
    """Move the clock 20 s past the next chosen time and force the job: it posts then and moves on a day."""
    expected = next_local(first_when_ms / 1000 if first_when_ms else d.epoch(), zone, hour, minute)
    d.set_clock_utc(int(expected.timestamp()) + 20)
    work = d.reminder_job("before-second-run")
    res["forced_job"] = d.force_job(work["system_id"])
    posted = d.wait_notification("Exercise", int(expected.timestamp() * 1000) - 1, 75)
    res["second_post_at"] = local(posted and posted["when"], zone)
    res["second_expected_at"] = expected.strftime("%Y-%m-%d %H:%M:%S %Z")
    after = d.reminder_job("after-second-run")
    following = next_local(int(expected.timestamp()) + 20, zone, hour, minute)
    res["next_run_after_second"] = local(after["next_run_ms"], zone)
    res["expected_next_after_second"] = following.strftime("%Y-%m-%d %H:%M:%S %Z")
    return bool(posted) and after["next_run_ms"] == int(following.timestamp() * 1000)


def first_run_at(next_ms, chosen_ms):
    """A first run is due at the chosen instant plus WorkManager's enqueue lag (milliseconds,
    never earlier): ReminderScheduler counts the delay from just before the enqueue."""
    return next_ms is not None and 0 <= next_ms - chosen_ms < 5_000


def verdict(checks, crashes, note=None):
    """The result over everything measured. A check is True, False, or None when the run could not
    measure it. FAIL when any measured check failed or the app crashed; otherwise INCONCLUSIVE when
    a check could not be measured; otherwise PASS."""
    checks = {k: None if v is None else bool(v) for k, v in checks.items()}
    failed = [k for k, v in checks.items() if v is False]
    if crashes:
        failed.append("no_crashes")
    unmeasured = [k for k, v in checks.items() if v is None]
    res = {"result": "FAIL" if failed else ("INCONCLUSIVE" if unmeasured else "PASS"),
           "checks": checks, "failed_checks": failed, "crashes": crashes}
    if unmeasured:
        res["unmeasured_checks"] = unmeasured
    if note:
        res["note"] = note
    return res


# ---- scenarios -----------------------------------------------------------------------------------
@scenario("guard")
def sc_guard(d, a):
    """The serial is the isolated emulator (properties, AVD name, locale) and the run lock is held."""
    return {"result": "PASS", "props": d.props, "screen": [d.w, d.h], "sdk": d.sdk()}


@scenario("clean-install")
def sc_clean_install(d, a):
    """A clean install offline is the candidate byte for byte and opens on the three onboarding choices."""
    d.airplane(True)
    d.fresh_install(a.apk)
    installed = d.installed_sha256()
    info, raw = d.package_info()
    d.write("dumpsys-package.txt", raw)
    d.launch(3)
    d.require_spartan()
    t = d.texts(d.dump())
    d.shot("onboarding")
    d.write("onboarding.txt", "\n".join(t) + "\n")
    network = d.network_state()
    want = ["Import my WHOOP export", "Explore a sample day", "Continue without data"]
    res = verdict({"installed_apk_is_candidate": installed == sha256(a.apk),
                   "onboarding_choices_shown": all(w in t for w in want),
                   "offline": offline(network)}, d.crashes())
    res.update({"installed_sha256": installed, "missing": [w for w in want if w not in t], "package": info,
                "network": network})
    return res


@scenario("sample-tabs")
def sc_sample_tabs(d, a):
    """Sample mode offline: each tab can be selected and captured; Today shows the "Sample data" label and the disclaimer."""
    d.airplane(True)
    d.fresh_install(a.apk)
    onboard_sample(d)
    pages = {}
    for t in TABS:
        d.tab(t)
        pages[t] = d.capture_scrolled("tab-" + t.lower())
    network = d.network_state()
    res = verdict({"all_tabs_selected_and_captured": all(pages.get(t) for t in TABS),
                   # The label's own text, exactly: other Today texts also mention sample data.
                   "sample_data_label_on_today": SAMPLE_LABEL in pages["Today"],
                   "disclaimer_on_today": any("not medical advice" in x for x in pages["Today"]),
                   "offline": offline(network)}, d.crashes())
    res.update({"texts_per_tab": {k: len(v) for k, v in pages.items()}, "network": network})
    return res


@scenario("feel")
def sc_feel(d, a):
    """No data: Today asks how you feel, plans from the answer without a number, keeps it after a restart, and a new answer replans."""
    d.airplane(True)
    d.fresh_install(a.apk)
    d.launch()
    d.wait_for("~A plan for the day ahead", 25)
    d.tap_node(d.scroll_to("Continue without data", max_swipes=8), 2.5)
    finish_onboarding(d)
    asked = today_texts(d, "feel-asked")
    d.to_top(3)
    d.tap_node(d.scroll_to("Good", text_only=True), 2.5)
    good = today_texts(d, "feel-good")
    d.sh("am force-stop " + PKG)
    d.launch()
    again = today_texts(d, "feel-good-restarted")
    d.to_top(3)
    d.tap("Change my answer", wait=1.5, text_only=True)
    d.tap_node(d.scroll_to("Worn out", text_only=True), 2.5)
    worn = today_texts(d, "feel-worn-out")
    question = "How do you feel today?"
    return verdict({
        "asks_without_data": question in asked and "Import my WHOOP export" in asked,
        "good_plans_a_steady_day": "A steady day" in good and "Steady cardio" in good and question not in good,
        "kept_after_restart": "A steady day" in again and "Steady cardio" in again,
        "worn_out_replans": "Make room for rest" in worn and "Steady cardio" not in worn,
        "never_a_number": not any(re.search(r"\d%", x) for x in good + again + worn),
        "never_sample": not any(SAMPLE_LABEL in x for x in asked + good + worn),
    }, d.crashes())


@scenario("upgrade")
def sc_upgrade(d, a):
    """In-place update from --from keeps onboarding, the dismissed reminder offer, reminders and the sample day."""
    if not a.from_apk:
        raise Refuse("upgrade needs --from PREVIOUS.apk")
    d.airplane(True)
    d.fresh_install(a.from_apk)
    from_installed = d.installed_sha256()
    onboard_sample(d)
    # The reminder offer, checked before notifications are granted (granting hides it anyway).
    d.tab("Today")
    try:
        d.scroll_to("Want a reminder for your plan?", max_swipes=10, text_only=True)
        offer_shown = True
    except Fail:
        offer_shown = False
    d.shot("before-offer")
    if offer_shown:
        d.tap("Not now", wait=2, text_only=True)
    offer_gone = "Want a reminder for your plan?" not in today_texts(d, "before-offer-dismissed")
    d.grant_notifications(True)
    set_reminder(d, "Exercise", 7, 35)
    before = {"reminders": reminders_snapshot(d), "today": today_signature(d, "before-today")}
    job_before = d.reminder_job("before-upgrade")
    info_before, _ = d.package_info()
    d.home()
    d.install(a.apk, replace=True)
    info_after, raw = d.package_info()
    d.write("dumpsys-package-after.txt", raw)
    installed = d.installed_sha256()
    d.launch(3)
    d.require_spartan()
    nodes = d.dump()
    d.shot("after-upgrade-launch")
    onboarding_again = d.find("Explore a sample day", nodes) is not None
    after = {"today": today_signature(d, "after-today"), "reminders": reminders_snapshot(d)}
    job_after = d.reminder_job("after-upgrade")
    # The offer would come back only without notification permission: revoke it and look again.
    d.grant_notifications(False)  # the system stops the app
    time.sleep(2)
    d.launch(3)
    offer_back = "Want a reminder for your plan?" in today_texts(d, "after-revoke-today")
    vc_before, vc_after = int(info_before.get("versionCode", 0)), int(info_after.get("versionCode", -1))
    checks = {
        "from_apk_was_installed": from_installed == sha256(a.from_apk),
        "offer_shown_before_grant": offer_shown,
        "offer_gone_after_not_now": offer_gone,
        "version_code_not_lower": vc_after >= vc_before,
        "installed_apk_is_candidate": installed == sha256(a.apk),
        "installed_apk_differs_from_previous": installed != sha256(a.from_apk),
        "updated_in_place": info_after.get("firstInstallTime") == info_before.get("firstInstallTime")
        and info_after.get("lastUpdateTime") != info_before.get("lastUpdateTime"),
        "no_onboarding_after_update": not onboarding_again,
        "reminders_unchanged": after["reminders"] == before["reminders"],
        "sample_day_unchanged": after["today"] == before["today"] and bool(before["today"]["items"]),
        # A job enqueued by the previous build may carry no hour/minute input (the app re-anchors it
        # from the saved reminder), so the gate is the live job's next run, not its input.
        "reminder_job_still_scheduled": job_before.get("next_run_ms") is not None
        and abs((job_after.get("next_run_ms") or 0) - job_before["next_run_ms"]) < 5_000,
        "dismissed_offer_stays_dismissed": not offer_back,
    }
    res = verdict(checks, d.crashes())
    res.update({"before": before, "after": after, "package_before": info_before, "package_after": info_after,
                "installed_sha256": installed,
                "job_before": dict({k: job_before.get(k) for k in ("id", "state_name", "input")},
                                   next_run=local(job_before.get("next_run_ms"), timezone.utc)),
                "job_after": dict({k: job_after.get(k) for k in ("id", "state_name", "input")},
                                  next_run=local(job_after.get("next_run_ms"), timezone.utc)),
                "same_job_id": job_after.get("id") == job_before.get("id"),
                "note": "versionCode may stay equal (decision: candidate and prior QA build are both 2). "
                        "The job gate is its next run; whether the update kept the same job id is recorded, not gated."})
    return res


@scenario("notif-deny")
def sc_notif_deny(d, a):
    """Denying the notification prompt from the offer leaves permission off and Reminders says so."""
    d.airplane(True)
    d.fresh_install(a.apk)
    onboard_sample(d)
    d.tab("Today")
    d.scroll_to("Want a reminder for your plan?", text_only=True)
    d.tap("Turn on", wait=2.5, text_only=True)
    d.wait_focus(PERMISSION_PKGS)
    d.shot("permission-dialog", allow=PERMISSION_PKGS)
    d.tap_node(d.wait_for("~Don", 10, pkgs=PERMISSION_PKGS), 2)
    d.require_spartan()
    open_reminders(d)
    t = d.capture_scrolled("reminders-denied")
    info, _ = d.package_info()
    res = verdict({"denied_note_shown": "Notifications are currently denied in system settings." in t,
                   "permission_not_granted": info["notifications"][:1] == ["false"]}, d.crashes())
    res["granted"] = info["notifications"]
    return res


@scenario("reminder")
def sc_reminder(d, a):
    """An Exercise reminder set a few minutes ahead posts once, within 90 s after its time and not before, then moves to the next day."""
    d.airplane(True)
    d.set_zone(TEST_ZONE)
    d.fresh_install(a.apk)
    d.grant_notifications(True)
    onboard_sample(d)
    zone = ZoneInfo(TEST_ZONE)
    t_set = d.epoch()
    due = reminder_due_soon(d, zone)
    set_reminder(d, "Exercise", due.hour, due.minute)
    d.shot("reminder-saved")
    job = d.reminder_job("after-save")
    d.home()
    due_s = int(due.timestamp())
    due_ms = due_s * 1000
    d.wait_until(due_s - 5)
    early = d.notifications_from_app("Exercise")
    posted = d.wait_notification("Exercise", due_ms - 1, 150)
    # A retried or repeated run would post again after WorkManager's backoff (10 s at least, 30 s by
    # default): keep watching until 90 s after the chosen time and 45 s after the post, then count.
    d.wait_until(max(due_s + 90, posted["when"] // 1000 + 45 if posted else 0))
    notes = d.save_notifications("after-due")
    counted_until = d.epoch()
    posts = exercise_posts(d, t_set)
    d.write("events-com.spartan.json", posts)
    after = d.reminder_job("after-post")
    following = next_local(due_s, zone, due.hour, due.minute)  # the same time tomorrow
    res = verdict({
        "scheduled_for_chosen_time": first_run_at(job.get("next_run_ms"), due_ms),
        "nothing_posted_before_time": not early and all(e["t"] * 1000 >= due_ms for e in posts),
        "posted": bool(posted),
        "posted_within_90s": bool(posted) and due_ms <= posted["when"] <= due_ms + 90_000,
        "posted_once": len(posts) == 1,
        "ran_exactly_once": after.get("period_count") == 1,
        "next_run_next_day_at_chosen_time": after.get("next_run_ms") == int(following.timestamp() * 1000),
    }, d.crashes())
    res.update({"zone": TEST_ZONE, "chosen_time": due.strftime("%H:%M"), "due": local(due_ms, zone),
                "posted_at": local(posted and posted["when"], zone), "post_events": len(posts),
                "posts_counted_until": local(counted_until * 1000, zone),
                "job_after": {k: after.get(k) for k in ("state_name", "period_count", "run_attempt_count", "generation")},
                "next_run": local(after.get("next_run_ms"), zone), "expected_next": following.strftime("%Y-%m-%d %H:%M:%S %Z"),
                "notifications": notes})
    return res


@scenario("rotation")
def sc_rotation(d, a):
    """Each tab stays selected through landscape and back (both reached, by layout and screenshot); after process death the task returns to Insights."""
    d.airplane(True)
    d.fresh_install(a.apk)
    onboard_sample(d)
    d.sh("settings put system accelerometer_rotation 0")
    details = {}
    for t in TABS:
        d.tab(t)
        d.shot("rot-%s-0" % t.lower())
        nodes, landscape, size = d.rotate(1, "rot-%s-1" % t.lower())
        mid = d.nav(nodes)
        nodes, portrait, size_back = d.rotate(0, "rot-%s-0b" % t.lower())
        back = d.nav(nodes)
        details[t] = {"landscape_reached": landscape, "landscape_screenshot": size,
                      "landscape_selected": mid["selected"] if mid else None,
                      "portrait_again": portrait, "portrait_screenshot": size_back,
                      "portrait_again_selected": back["selected"] if back else None}
    checks = {
        "landscape_reached_on_every_tab": all(v["landscape_reached"] for v in details.values()),
        "portrait_again_on_every_tab": all(v["portrait_again"] for v in details.values()),
        "tab_kept_through_rotation": all(v["landscape_selected"] == t and v["portrait_again_selected"] == t
                                         for t, v in details.items()),
    }
    d.tab("Insights")
    pid_before = d.sh("pidof " + PKG, check=False).strip()
    d.home()
    d.sh("am kill " + PKG)
    time.sleep(1.5)
    pid_killed = d.sh("pidof " + PKG, check=False).strip()
    if pid_killed:
        res = verdict(dict(checks, process_was_restarted=None, insights_restored_after_process_death=None),
                      d.crashes(), "am kill did not end the backgrounded process, so process death was not exercised.")
        res["details"] = details
        return res
    d.resume_task()
    d.require_spartan()
    pid_after = d.sh("pidof " + PKG, check=False).strip()
    restored = d.nav()
    d.shot("after-process-death")
    details["process_death"] = {"pid_before": pid_before, "pid_after": pid_after,
                                "selected_after": restored["selected"] if restored else None}
    res = verdict(dict(checks, process_was_restarted=bool(pid_after) and pid_after != pid_before,
                       insights_restored_after_process_death=bool(restored) and restored["selected"] == "Insights"),
                  d.crashes())
    res["details"] = details
    return res


@scenario("small-200")
def sc_small_200(d, a):
    """Captures every tab and Reminders on a small screen at 200% text, for the human clipping review."""
    d.airplane(True)
    d.fresh_install(a.apk)
    d.sh("wm size 720x1552")
    d.sh("wm density 360")
    d.sh("settings put system font_scale 2.0")
    time.sleep(2)
    d.refresh_size()
    onboard_sample(d)
    seen, errors = visit_all(d, "small")
    return captured(d, seen, errors, "Review the PNGs for clipping and overlap; only crashes are checked.")


@scenario("tablet")
def sc_tablet(d, a):
    """Captures every tab and Reminders on a tablet-sized display in portrait, then in landscape, for human review."""
    d.airplane(True)
    d.fresh_install(a.apk)
    d.sh("wm size 1600x2560")
    d.sh("wm density 320")
    time.sleep(2)
    d.refresh_size()
    onboard_sample(d)
    d.sh("settings put system accelerometer_rotation 0")  # the driver sets each orientation itself
    layout = {}
    nodes, layout["portrait_reached"], _ = d.rotate(0, "tablet-check-portrait")
    nav = d.nav(nodes)
    layout["portrait_navigation"] = nav["layout"] if nav else None
    if layout["portrait_reached"]:
        seen, errors = visit_all(d, "tablet-portrait")
    else:  # captures would be mislabelled landscape pages
        seen, errors = {}, ["portrait: the display did not turn to portrait"]
    try:
        d.tab("Today")
        nodes, layout["landscape_reached"], _ = d.rotate(1, "tablet-check-landscape")
        nav = d.nav(nodes)
        layout["landscape_navigation"] = nav["layout"] if nav else None
        if not layout["landscape_reached"]:  # captures would be mislabelled portrait pages
            raise Fail("the display did not turn to landscape")
    except Fail as e:
        errors.append("landscape: %s" % e)
    else:
        more, more_errors = visit_all(d, "tablet-landscape")
        seen.update({"landscape-" + k: v for k, v in more.items()})
        errors += ["landscape " + e for e in more_errors]
    res = captured(d, seen, errors, "Review the PNGs for layout; only crashes are checked. "
                                    "The navigation layout (bar or rail) is recorded, not gated.")
    res["layout"] = layout
    return res


@scenario("aids")
def sc_aids(d, a):
    """Captures every tab and Reminders at 200% text with animations off, for the human review."""
    # No grayscale pass: the grayscale filter is a display transform that screenshots leave out, so its
    # captures came out in color. A person checks grayscale on a device's screen.
    d.airplane(True)
    d.fresh_install(a.apk)
    onboard_sample(d)
    for k in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"):
        d.sh("settings put global %s 0" % k)
    d.sh("settings put system font_scale 2.0")
    time.sleep(1.5)
    seen, errors = visit_all(d, "font200-noanim")
    return captured(d, seen, errors,
                    "Aids for the human 200% text and reduced-motion review; nothing else is checked.")


def erase_state(d, label):
    files = d.app_files()
    d.write("app-files-%s.txt" % label, "\n".join(files) + "\n")
    rows = d.work_rows(label)
    tables = d.table_counts(label)
    prefs = d.read_app_file("files/datastore/spartan_preferences.preferences_pb")
    tokens = d.read_app_file("shared_prefs/spartan_secure_tokens.xml")
    state = {"files": files, "reminder_jobs": [{k: r.get(k) for k in ("state_name", "unique_names", "input")} for r in rows],
             "live_reminder_jobs": len([r for r in rows if r.get("state") in LIVE_WORK]),
             "tables": tables["counts"], "audit": tables["audit"], "db_copy": tables["copy"],
             "datastore_keys": datastore_keys(prefs) if prefs is not None else None,
             "token_entries": shared_pref_names(tokens) if tokens is not None else None}
    d.write("state-%s.json" % label, state)
    return state


def erase_checks(after):
    """The erase gates for one app state (see erase_state); also run offline by --self-test."""
    files = after["files"]
    leftover = {t: c for t, c in after["tables"].items() if t not in SYSTEM_TABLES and t != "audit_events" and c}
    unexpected = [f for f in files if not any(p.fullmatch(f) for p in AFTER_ERASE_ALLOWED)]
    checks = {
        "photo_folder_empty": not any(f.startswith("files/profile/") for f in files),
        "exports_empty": not any(f.startswith("cache/exports/") for f in files),
        "no_reminder_jobs_left": not after["reminder_jobs"],
        "all_tables_empty": bool(after["tables"]) and not leftover,
        "audit_only_erase_marker": after["audit"] == [["DATA", "ALL_DATA_DELETED"]],
        "settings_cleared": after["datastore_keys"] is not None and set(after["datastore_keys"]) <= ERASED_PREF_KEYS,
        "no_token_entries": after["token_entries"] is None or set(after["token_entries"]) <= TOKEN_KEYSETS,
        "no_unexpected_files": not unexpected,
    }
    return checks, leftover, unexpected


@scenario("erase")
def sc_erase(d, a):
    """Delete my data removes the photo, the export, reminders and their jobs, every row and the settings."""
    d.airplane(True)
    d.cleanup_driver_files()
    require_only_driver_pictures(d)
    photos = make_synthetic_photos(d.out / "inputs")
    d.fresh_install(a.apk)
    d.grant_notifications(True)
    onboard_sample(d)
    zone = d.zone()
    set_reminder(d, "Exercise", 7, 35)
    _, picked = add_photo(d, photos[0], "1", zone, [])
    create_export(d)
    before = erase_state(d, "before")
    setup = {"photo_saved": "files/profile/profile.jpg" in before["files"],
             "export_written": any(f.startswith("cache/exports/") for f in before["files"]),
             "reminder_job_live": before["live_reminder_jobs"] >= 1,
             "reminder_row_saved": before["tables"].get("reminders", 0) >= 1,
             "settings_saved": "onboarding_complete" in (before["datastore_keys"] or [])}
    if not all(setup.values()):
        raise Fail("setup did not create everything erase must delete: %s" % setup)
    open_privacy(d)
    d.tap_node(d.scroll_to("Delete my data", text_only=True), 1.5)
    d.wait_for("Delete my data?", 5, text_only=True)
    d.shot("erase-dialog")
    d.tap("Delete", wait=2, text_only=True)
    try:
        d.wait_for("Import my WHOOP export", 30, text_only=True)
        onboarding = True
    except Fail:
        onboarding = False
    d.shot("after-erase")
    time.sleep(3)  # the second WorkManager sweep runs after the store is empty
    after = erase_state(d, "after")
    checks, leftover, unexpected = erase_checks(after)
    res = verdict(dict(back_on_onboarding=onboarding, **checks), d.crashes())
    res.update({"setup": setup, "picked": picked, "non_empty_tables": leftover, "unexpected_files": unexpected,
                "audit_after": after["audit"], "datastore_keys_after": after["datastore_keys"],
                "notifications_after": d.save_notifications("after-erase"),
                "note": "Sample mode stores no WHOOP tokens, so no_token_entries shows none are left, "
                        "not that erase removes them."})
    return res


@scenario("import")
def sc_import(d, a):
    """A non-WHOOP file is refused; set A (ending today) shows its own recovery; set S (3 days old) waits for newer data."""
    if not a.fixtures:
        raise Refuse("import needs --fixtures DIR from make_fixtures.py")
    fx = Path(a.fixtures)
    info = verify_fixtures(fx)
    today = d.local_date()
    res = {"fixtures": {"folder": fx.name, "FIXTURES.txt_sha256": info["listing_sha256"],
                        "set_A_ends": info["a_end"].isoformat(), "set_S_ends": info["s_end"].isoformat()},
           "emulator_date": today.isoformat()}
    if info["a_end"] != today:
        res.update({"result": "INCONCLUSIVE", "note": "fixture set A ends %s but the emulator's local date is %s; "
                    "regenerate the fixtures today with make_fixtures.py" % (info["a_end"], today)})
        return res
    score, cycle = expected_recovery(fx / "whoop-A" / "physiological_cycles.csv", info["a_end"])
    if score is None:
        res.update({"result": "INCONCLUSIVE", "note": "set A has no cycle that wakes on %s" % info["a_end"]})
        return res
    expected_text = ", %d percent." % score  # the recovery line Today speaks
    d.airplane(True)
    d.cleanup_driver_files()
    extra = [n for n in d.sh("ls -A /sdcard/Download 2>/dev/null", check=False).split() if n != SYNTH]
    if extra:
        raise Refuse("Download on the emulator holds %d other item(s); the document picker would show them" % len(extra))
    verify_fixtures(fx)  # unchanged since the start of the run
    d.sh("mkdir -p %s/whoop-A %s/whoop-S %s/bad" % ((REMOTE_FIXTURES,) * 3))
    for rel in fixture_files():
        d.push(fx / rel, "%s/%s" % (REMOTE_FIXTURES, "bad/bad.csv" if rel == "bad.csv" else rel))
    d.fresh_install(a.apk)
    d.launch(3)
    # 1) Not a WHOOP export: a clear message, nothing imported, a retry is possible.
    d.tap_node(d.scroll_to("Import my WHOOP export", text_only=True), 2.5)
    docs_open(d, "Download", SYNTH, "bad")
    docs_pick(d, "bad.csv")
    time.sleep(2)
    bad = d.texts(d.dump())
    d.shot("import-bad")
    d.write("import-bad.txt", "\n".join(bad) + "\n")
    bad_message = any("Import didn" in x or "looked like a WHOOP export" in x for x in bad)
    for label in ("Dismiss", "OK", "Close", "Got it"):
        n = d.find(label, text_only=True)
        if n:
            d.tap_node(n, 1.5)
            break
    # 2) Set A, every CSV: Today shows set A's own recovery for today.
    d.tap_node(d.scroll_to("Import my WHOOP export", text_only=True), 2.5)
    docs_open(d, "Download", SYNTH, "whoop-A")
    docs_pick(d, *WHOOP_FILES)
    finish_onboarding(d)
    today_a = today_texts(d, "import-A-today")
    crashes = d.crashes()  # the next fresh install uninstalls the app and clears the log buffers
    # 3) Stale input: a fresh install importing set S (newest day three days ago).
    d.fresh_install(a.apk)
    d.launch(3)
    d.tap_node(d.scroll_to("Import my WHOOP export", text_only=True), 2.5)
    docs_open(d, "Download", SYNTH, "whoop-S")
    docs_pick(d, *WHOOP_FILES)
    finish_onboarding(d)
    today_s = today_texts(d, "import-S-today")
    today_s = [plain_spaces(x) for x in today_s]
    network = d.network_state()
    holding_want = "Your files end on %s. Spartan will not guess." % short_date(info["s_end"])
    res.update(verdict({
        "bad_file_message": bad_message,
        "set_A_recovery_shown": any(expected_text in x for x in today_a),
        "set_A_not_sample": not any("SAMPLE" in x.upper() for x in today_a),
        "set_A_is_today": today_header(today) in today_a,
        "set_S_holding_note": holding_want in today_s,
        "offline": offline(network),
    }, crashes + d.crashes()))
    res.update({"expected_recovery_text": expected_text, "expected_from_cycle_starting": cycle,
                "expected_holding_note": holding_want,
                "holding_lines": [x for x in today_s if "Your files end on" in x][:2], "network": network})
    return res


@scenario("photo")
def sc_photo(d, a):
    """A synthetic picture with EXIF is saved as one private 0600 JPEG without EXIF; replace changes it; remove deletes it."""
    d.airplane(True)
    d.cleanup_driver_files()
    require_only_driver_pictures(d)
    photos = make_synthetic_photos(d.out / "inputs")
    sources = {p["name"]: photo_exif_facts(p["path"].read_bytes()) for p in photos}
    d.fresh_install(a.apk)
    onboard_sample(d)
    zone = d.zone()
    pushed = []
    _, picked1 = add_photo(d, photos[0], "1", zone, pushed)
    first = stored_photo(d, "1")
    _, picked2 = add_photo(d, photos[1], "2", zone, pushed, change=True)
    second = stored_photo(d, "2")
    open_about_you(d)
    d.tap("Remove photo", wait=3, text_only=True)
    try:
        d.wait_for("Add photo", 10, text_only=True)
        removed_ui = True
    except Fail:
        removed_ui = False
    d.shot("removed")
    entries_after = d.sh("ls -A %s 2>/dev/null" % shlex.quote(d.app_path("files/profile")), check=False).split()
    originals = {p["name"]: d.sh("sha256sum %s/%s" % (REMOTE_PICTURES, p["name"])).split()[0] == p["sha256"] for p in photos}

    checks = {
        "sources_have_exif": all(f["png"] and f["exif"] and f["orientation"] and f["marker"] for f in sources.values()),
        "saved_one_private_jpeg_without_exif": stored_photo_ok(first),
        "replaced_one_private_jpeg_without_exif": stored_photo_ok(second),
        "replace_changed_stored_photo": bool(first["sha256"]) and second["sha256"] != first["sha256"],
        "remove_deleted_it": "profile.jpg" not in entries_after,
        "add_photo_offered_again": removed_ui,
        "originals_unchanged": all(originals.values()),
    }
    res = verdict(checks, d.crashes())
    res.update({"inputs": [{k: p[k] for k in ("name", "sha256", "orientation", "look_for")} for p in photos],
                "source_exif": sources, "picked": [picked1, picked2], "stored": [first, second],
                "profile_dir_after_remove": entries_after,
                "note": "Orientation is a human check: see crop-1.png and crop-2.png against inputs[].look_for."})
    return res


def today_header_now(d, nodes=None):
    nodes = d.dump() if nodes is None else nodes
    return next((n["text"] for n in nodes if n["pkg"] == PKG and HEADER.match(n["text"])), None)


def settled(d, label, pause=0.6, tries=6):
    """The node labelled [label] once two reads [pause] s apart show it in the same place (a sheet
    that is still sliding in or out is not tapped: the tap could land on the tab bar below), or
    None when it is gone or never settles."""
    prev = d.find(label, text_only=True)
    for _ in range(tries):
        if prev is None:
            return None
        time.sleep(pause)
        now = d.find(label, text_only=True)
        if now is not None and now["bounds"] == prev["bounds"]:
            return now
        prev = now
    return None


def note_reflection_sheet(d, nodes, shown, shot):
    """If the evening reflection sheet is in [nodes]: note the emulator's local time in [shown],
    screenshot the sheet and close it with one tap on "Not tonight" once the sheet has settled
    (never BACK or a swipe, so every showing is seen and closed the same way), or note that the
    app took it away first. Returns whether it was showing."""
    if not d.find(REFLECTION_TITLE, nodes, text_only=True):
        return False
    entry = {"at": d.sh("date '+%Y-%m-%d %H:%M:%S'").strip(), "closed_by": "the app"}
    shown.append(entry)
    d.shot("%s-reflection-sheet-%d" % (shot, len(shown)))
    taps = 0
    for _ in range(2):
        button = settled(d, "Not tonight")
        if button is None:
            break
        d.tap_node(button, 0)
        taps += 1
        entry["closed_by"] = "Not tonight"
        end = time.time() + 8  # the dismissal is saved, then the sheet slides away
        while time.time() < end and d.find(REFLECTION_TITLE, text_only=True):
            time.sleep(1)
        if not d.find(REFLECTION_TITLE, text_only=True):
            return True
    if d.find(REFLECTION_TITLE, text_only=True):
        raise Fail("the reflection sheet stayed open ('Not tonight' tapped %d time(s))" % taps)
    return True


def today_top(d, shown, shot):
    """Today selected and at its top (the header shows). The reflection sheet, which hides Today
    from the UI dump, is noted and closed whenever it shows (see note_reflection_sheet)."""
    for _ in range(14):
        d.require_spartan()
        nodes = d.dump()
        if note_reflection_sheet(d, nodes, shown, shot):
            continue
        nav = d.nav(nodes)
        if nav is None:
            d.sh("input keyevent KEYCODE_BACK")
            time.sleep(1.2)
        elif nav["selected"] != "Today":
            d.tap_node(nav["items"]["Today"], 1.8)
        elif today_header_now(d, nodes):
            return
        else:
            d.swipe_down(0.55)
    raise Fail("could not bring Today's header into view")


def wait_header(d, want, shot, shown, longest=75):
    """Watch Today's header until it reads [want], for up to [longest] seconds: the app checks
    the local date once a minute. The reflection sheet is noted and closed whenever it shows; if
    another tab is found selected (a tap that reached the tab bar), Today is selected again, and
    if its header has scrolled away, Today is scrolled back to the top. Returns the last header
    read (None if it never was readable), the seconds waited and how often Today had to be
    selected again."""
    t0, header, reselected, looked_again = time.time(), None, 0, False
    while True:
        d.require_spartan()
        nodes = d.dump()
        if note_reflection_sheet(d, nodes, shown, shot):
            nodes = d.dump()
        nav, now = d.nav(nodes), today_header_now(d, nodes)
        if nav and nav["selected"] != "Today":
            d.tap_node(nav["items"]["Today"], 1.8)
            reselected += 1
        elif now:
            header = now
        elif nav:
            d.swipe_down(0.55)  # Today is selected but its header has scrolled away
        if header == want and not looked_again:
            looked_again = True  # one more look: a sheet that the date change brings back belongs here
            time.sleep(3)
            continue
        if header == want or time.time() - t0 > longest:
            d.shot(shot)
            return header, round(time.time() - t0), reselected
        time.sleep(4)


def reflection_checks(shown_at):
    """The evening reflection sheet, from its showings in the order they happened ({"at": the
    emulator's local "YYYY-MM-DD HH:MM:SS", "closed_by"}, grouped by watch): offered only from
    REFLECTION_HOUR on (the app's rule), and, once "Not tonight" closed it, not again on the same
    local date (the app keeps the offer away until the next day)."""
    dismissed, again, evening = set(), False, True
    for e in (e for es in shown_at.values() for e in es):
        day, hour = e["at"].split()[0], int(e["at"].split()[1].split(":")[0])
        evening = evening and hour >= REFLECTION_HOUR
        again = again or day in dismissed
        if e["closed_by"] == "Not tonight":
            dismissed.add(day)
    return {"reflection_offered_only_in_the_evening": evening, "reflection_sheet_stays_dismissed": not again}


@scenario("time-rollover")
def sc_time(d, a):
    """Today shows the new local date within 75 s of midnight (foreground and resumed) and of zone changes; the evening reflection sheet shows only in the evening and, after 'Not tonight', not again that day."""
    d.airplane(True)
    d.root()
    d.sh("settings put global auto_time 0")
    d.set_zone(TEST_ZONE)
    d.fresh_install(a.apk)
    onboard_sample(d)
    la = ZoneInfo(TEST_ZONE)
    day = d.local_date()

    def midnight(n):  # the start of day + n, as an epoch second
        x = day + timedelta(days=n)
        return int(datetime(x.year, x.month, x.day, tzinfo=la).timestamp())
    res = {"zone": TEST_ZONE, "note": "The app re-reads the local date once a minute while it runs; each header "
                                      "is watched for up to 75 s. A header that was never readable is unmeasured.",
           "reflection_sheet_shown_at": {}}

    def shown(key):
        return res["reflection_sheet_shown_at"].setdefault(key, [])

    def watch(key, want, shot):
        header, waited, reselected = wait_header(d, want, shot, shown(key))
        res.update({"header_" + key: header, "expected_" + key: want, "seconds_" + key: waited})
        if reselected:
            res["today_selected_again_" + key] = reselected
        return None if header is None else header == want
    # 1) In the foreground across midnight.
    d.set_clock_utc(midnight(1) - 120)
    d.resume_task()
    today_top(d, shown("before_midnight"), "before-midnight")
    before_ok = watch("before_midnight", today_header(day), "before-midnight")
    d.wait_until(midnight(1))
    foreground_ok = watch("foreground_after_midnight", today_header(day + timedelta(days=1)), "after-midnight-foreground")
    # 2) In the background across the next midnight, then resumed 70 s later.
    d.set_clock_utc(midnight(2) - 90)
    d.home()
    d.wait_until(midnight(2) + 70)
    d.resume_task()
    today_top(d, shown("after_resume"), "after-midnight-resumed")
    resume_ok = watch("after_resume", today_header(day + timedelta(days=2)), "after-midnight-resumed")
    d.capture_scrolled("after-midnight-resumed-page")
    # 3) Zone changes that move the local date back and forward.
    zone_results = []
    for zone in ("Pacific/Honolulu", "Asia/Tokyo"):
        d.set_zone(zone)
        key, shot = "in_" + zone, "tz-" + zone.split("/")[-1].lower()
        today_top(d, shown(key), shot)
        zone_results.append(watch(key, today_header(d.local_date()), shot))
    d.sync_clock()
    zones_ok = False if False in zone_results else (None if None in zone_results else True)
    res["reflection_sheet_shown_at"] = {k: v for k, v in res["reflection_sheet_shown_at"].items() if v}
    res.update(verdict(dict({"header_before_midnight": before_ok, "header_moves_in_foreground": foreground_ok,
                             "header_moves_after_resume": resume_ok, "header_follows_zone_changes": zones_ok},
                            **reflection_checks(res["reflection_sheet_shown_at"])), d.crashes()))
    return res


@scenario("reminder-late")
def sc_reminder_late(d, a):
    """A reminder held back past its time (app force-stopped) posts once when the app starts, then returns to the chosen time."""
    d.airplane(True)
    d.root()
    d.sh("settings put global auto_time 0")
    d.set_zone(TEST_ZONE)
    d.fresh_install(a.apk)
    d.grant_notifications(True)
    onboard_sample(d)
    zone = ZoneInfo(TEST_ZONE)
    due = reminder_due_soon(d, zone)
    t_set = d.epoch()
    set_reminder(d, "Exercise", due.hour, due.minute)
    d.home()
    res = {"method": "force-stop (a stopped app runs no jobs; this is not Doze coverage)", "zone": TEST_ZONE,
           "chosen_time": due.strftime("%H:%M"), "due": due.strftime("%Y-%m-%d %H:%M:%S %Z")}
    d.sh("am force-stop " + PKG)
    d.wait_until(int(due.timestamp()) + 120)
    res["posted_while_stopped"] = [local(n["when"], zone) for n in d.notifications_from_app("Exercise")]
    d.launch(3)
    d.home()
    first = d.wait_notification("Exercise", int(due.timestamp() * 1000) - 1, 180)
    res["first_post_at"] = local(first and first["when"], zone)
    time.sleep(10)  # a duplicate post would land by now
    posts = exercise_posts(d, t_set)
    d.write("events-com.spartan-late.json", posts)
    res["post_events_after_late_run"] = len(posts)
    late = bool(first) and first["when"] >= int(due.timestamp() * 1000) + 60_000
    if not first:
        res.update(verdict({"posted_after_restart": False}, d.crashes(), "No reminder posted after the app started again."))
        return res
    if not late or res["posted_while_stopped"]:
        res.update(verdict({"posted_once": len(posts) == 1, "held_back_past_its_time": None}, d.crashes(),
                           "The run was not held back until after the chosen time, so lateness was not exercised."))
        return res
    work = d.reminder_job("after-late-run")
    expected = next_local(first["when"] / 1000, zone, due.hour, due.minute)
    res.update({"job": {k: work.get(k) for k in ("state_name", "period_count", "generation", "input_keys")},
                "next_run_after_late": local(work["next_run_ms"], zone),
                "expected_next_after_late": expected.strftime("%Y-%m-%d %H:%M:%S %Z")})
    second = second_run(d, zone, due.hour, due.minute, first["when"], res)
    res.update(verdict({"posted_once_when_late": len(posts) == 1,
                        "ran_exactly_once": work.get("period_count") == 1,
                        "next_run_back_at_chosen_time": work["next_run_ms"] == int(expected.timestamp() * 1000),
                        "second_day_posts_and_moves_on": second}, d.crashes()))
    return res


@scenario("reminder-zone")
def sc_reminder_zone(d, a):
    """A zone change wakes the reminder before its local time: nothing posts early; it posts at the chosen time there."""
    d.airplane(True)
    d.root()
    d.sh("settings put global auto_time 0")
    d.set_zone(TEST_ZONE)
    d.fresh_install(a.apk)
    d.grant_notifications(True)
    onboard_sample(d)
    home, away = ZoneInfo(TEST_ZONE), ZoneInfo("Pacific/Honolulu")
    due = reminder_due_soon(d, home)
    t_set = d.epoch()
    set_reminder(d, "Exercise", due.hour, due.minute)
    d.home()
    d.set_zone("Pacific/Honolulu")
    res = {"chosen_time": due.strftime("%H:%M"), "scheduled_in": TEST_ZONE, "moved_to": str(away),
           "wake_instant": due.strftime("%Y-%m-%d %H:%M:%S %Z")}
    d.wait_until(int(due.timestamp()) + 60)
    time.sleep(10)
    early = d.notifications_from_app("Exercise")
    early_events = exercise_posts(d, t_set)
    d.write("events-com.spartan-zone.json", early_events)
    res["posted_at_wake"] = [local(n["when"], away) for n in early]
    res["post_events_at_wake"] = len(early_events)
    work = d.reminder_job("after-early-wake")
    expected = next_local(int(due.timestamp()), away, due.hour, due.minute)
    res.update({"job": {k: work.get(k) for k in ("state_name", "period_count", "generation", "input_keys")},
                "next_run_after_wake": local(work["next_run_ms"], away),
                "expected_next_after_wake": expected.strftime("%Y-%m-%d %H:%M:%S %Z")})
    if work.get("period_count", 0) < 1:
        res.update(verdict({"nothing_posted_early": not early and not early_events,
                            "next_run_at_local_time_in_new_zone": None, "posts_at_chosen_time_there": None}, d.crashes(),
                           "The job had not run at the original instant, so the wake after the zone change was not exercised."))
        return res
    second = second_run(d, away, due.hour, due.minute, None, res)
    res.update(verdict({"nothing_posted_early": not early and not early_events,
                        "next_run_at_local_time_in_new_zone": work["next_run_ms"] == int(expected.timestamp() * 1000),
                        "posts_at_chosen_time_there": second}, d.crashes()))
    return res


@scenario("notif-revoke")
def sc_notif_revoke(d, a):
    """Notifications revoked in system settings: Reminders says so and the saved 07:35 every-day Exercise reminder stays on."""
    d.airplane(True)
    d.fresh_install(a.apk)
    d.grant_notifications(True)
    onboard_sample(d)
    saved = set_reminder(d, "Exercise", 7, 35)
    granted_before = d.package_info()[0]["notifications"]
    d.grant_notifications(False)  # the system stops the app
    time.sleep(2)
    d.launch(3)
    d.require_spartan()
    open_reminders(d)
    t = d.capture_scrolled("reminders-after-revoke")
    state = reminder_state(d, "Exercise")
    info, _ = d.package_info()
    res = verdict({"granted_before": granted_before[:1] == ["true"],
                   "revoked_after": info["notifications"][:1] == ["false"],
                   "denied_note_shown": "Notifications are currently denied in system settings." in t,
                   "reminder_time_kept": state["time"] == "07:35",
                   "reminder_still_on": state["on"],
                   "reminder_frequency_kept": state["frequency"] == saved["frequency"] == DEFAULT_FREQUENCY}, d.crashes())
    res.update({"saved": saved, "after_revoke": state})
    return res


@scenario("reminder-dst")
def sc_reminder_dst(d, a):
    """A reminder set just before clocks spring forward posts at the chosen local time, not early and not an hour late."""
    d.airplane(True)
    d.root()
    d.sh("settings put global auto_time 0")
    d.set_zone(TEST_ZONE)
    d.fresh_install(a.apk)
    d.grant_notifications(True)
    onboard_sample(d)
    la = ZoneInfo(TEST_ZONE)
    gap_start = datetime(2027, 3, 14, 1, 57, 30, tzinfo=la)  # 02:00 PST becomes 03:00 PDT
    chosen = datetime(2027, 3, 14, 3, 0, tzinfo=la)
    chosen_ms = int(chosen.timestamp() * 1000)
    d.set_clock_utc(int(gap_start.timestamp()))
    t_set = d.epoch()
    set_reminder(d, "Exercise", 3, 0)
    d.home()
    res = {"clock_set_to": gap_start.strftime("%Y-%m-%d %H:%M:%S %Z"), "chosen": chosen.strftime("%Y-%m-%d %H:%M %Z"),
           "real_minutes_until_chosen": round((chosen.timestamp() - d.epoch()) / 60, 1)}
    work = d.reminder_job("scheduled")
    res["first_run_scheduled_for"] = local(work.get("next_run_ms"), la)
    if res["real_minutes_until_chosen"] <= 0:
        res.update(verdict({"scheduled_for_chosen_time": None, "nothing_posted_early": None, "posted_on_time": None,
                            "next_run_next_day_at_chosen_time": None}, d.crashes(),
                           "Setting the reminder took past the chosen time, so the gap was not exercised."))
        return res
    d.wait_until(int(chosen.timestamp()) + 50)
    time.sleep(10)
    posted = d.wait_notification("Exercise", chosen_ms - 1, 20)
    posts = exercise_posts(d, t_set)
    d.write("events-com.spartan-dst.json", posts)
    res["posted_at"] = local(posted and posted["when"], la)
    after = d.reminder_job("after")
    following = datetime(2027, 3, 15, 3, 0, tzinfo=la)
    res.update({"next_run": local(after["next_run_ms"], la), "expected_next": following.strftime("%Y-%m-%d %H:%M:%S %Z"),
                "post_events": len(posts)})
    res.update(verdict({"scheduled_for_chosen_time": first_run_at(work.get("next_run_ms"), chosen_ms),
                        "nothing_posted_early": all(e["t"] * 1000 >= chosen_ms for e in posts),
                        "posted_on_time": bool(posted) and chosen_ms <= posted["when"] < chosen_ms + 90_000,
                        "next_run_next_day_at_chosen_time": after["next_run_ms"] == int(following.timestamp() * 1000)},
                       d.crashes()))
    return res


# ---- self-test (offline) ---------------------------------------------------------------------------
SAMPLE_DUMP = """Current Notification Manager state (filtered to 'com.spartan'):
  Notification List:
    NotificationRecord(0x0a: pkg=com.spartan user=UserHandle{0} id=2056323544 tag=null importance=3 key=0|com.spartan|2056323544|null|10207: Notification(channel=spartan_reminders))
      uid=10207 userId=0
      when=1797409000000
      extras={
        android.title=String (Exercise)
        android.text=String (Time for your planned movement.)
      }
  mArchive=Archive (0 notifications)

  Notification listeners:
      com.example.listener/.Service (user: 0 isPrimary: true)
"""


def self_test():
    """Offline checks of the pure helpers; no device is touched."""
    results = []

    def check(name, ok):
        results.append((name, bool(ok)))

    utc, la = timezone.utc, ZoneInfo("America/Los_Angeles")

    def nl(after_utc, hour, minute):
        return next_local(after_utc.timestamp(), la, hour, minute)
    # Spring forward 2027-03-14: 02:00 PST becomes 03:00 PDT. java.time moves 02:30 to 03:30 PDT.
    got = nl(datetime(2027, 3, 14, 9, 59, tzinfo=utc), 2, 30)
    check("next_local gap: 02:30 from 01:59 PST is 03:30 PDT the same day",
          got.timestamp() == datetime(2027, 3, 14, 10, 30, tzinfo=utc).timestamp() and got.utcoffset() == timedelta(hours=-7))
    got = nl(datetime(2027, 3, 14, 10, 10, tzinfo=utc), 2, 30)
    check("next_local gap: 02:30 from 03:10 PDT is still 03:30 PDT the same day (an instant compare)",
          got.timestamp() == datetime(2027, 3, 14, 10, 30, tzinfo=utc).timestamp())
    # Fall back 2027-11-07: 01:00-01:59 happens twice; java.time takes the earlier (PDT) offset.
    got = nl(datetime(2027, 11, 7, 9, 20, tzinfo=utc), 1, 30)
    check("next_local overlap: 01:30 from 01:20 PST (second pass) is the next day",
          got.timestamp() == datetime(2027, 11, 8, 9, 30, tzinfo=utc).timestamp())
    got = nl(datetime(2027, 11, 7, 7, 50, tzinfo=utc), 1, 30)
    check("next_local overlap: 01:30 from 00:50 PDT is 01:30 PDT the same day",
          got.timestamp() == datetime(2027, 11, 7, 8, 30, tzinfo=utc).timestamp())
    got = nl(datetime(2027, 1, 10, 16, 0, tzinfo=utc), 8, 0)
    check("next_local: the chosen minute itself is not after now, so tomorrow",
          got.timestamp() == datetime(2027, 1, 11, 16, 0, tzinfo=utc).timestamp())

    base = {"last_enqueue_time": 1000, "initial_delay": 500, "interval_duration": 86_400_000,
            "next_schedule_time_override": MAX_LONG}
    check("next_run_ms first run", next_run_ms(dict(base, period_count=0)) == 1500)
    check("next_run_ms later runs", next_run_ms(dict(base, period_count=2)) == 1000 + 86_400_000)
    check("next_run_ms override, first run", next_run_ms(dict(base, period_count=0, next_schedule_time_override=5000)) == 5000)
    check("next_run_ms override clamped to 15 min after the last run",
          next_run_ms(dict(base, period_count=1, next_schedule_time_override=5000)) == 1000 + MIN_PERIODIC_MS)
    check("next_run_ms override later than the clamp",
          next_run_ms(dict(base, period_count=1, next_schedule_time_override=2_000_000)) == 2_000_000)

    with tempfile.TemporaryDirectory() as tmp:
        photos = make_synthetic_photos(Path(tmp))
        datas = [p["path"].read_bytes() for p in photos]
        chunks = [png_chunks(x) for x in datas]
        check("PNG writer: chunks are IHDR, eXIf, IDAT, IEND with valid CRCs",
              all([c[0] for c in ch] == [b"IHDR", b"eXIf", b"IDAT", b"IEND"] and all(c[2] for c in ch) for ch in chunks))
        tags = [ifd0(exif_block(x)) for x in datas]
        check("PNG eXIf reader: orientation and marker read back",
              [t.get(0x0112) for t in tags] == [6, 3] and all(EXIF_MARKER in t.get(0x010E, "") for t in tags))
        check("two distinct synthetic pictures", photos[0]["sha256"] != photos[1]["sha256"])
        facts = photo_exif_facts(datas[0])
        check("photo facts for a source", facts["png"] and facts["exif"] and facts["marker"] and facts["orientation"] == 6)
    tiff = tiff_exif(1, EXIF_MARKER + " jpeg")
    app1 = b"Exif\0\0" + tiff
    jpeg = b"\xff\xd8" + b"\xff\xe0\x00\x10JFIF\x00\x01\x01\x00\x00\x01\x00\x01\x00\x00" + \
        b"\xff\xe1" + struct.pack(">H", len(app1) + 2) + app1 + b"\xff\xda\x00\x02" + b"\x00" * 8 + b"\xff\xd9"
    check("JPEG APP1 Exif detected", ifd0(jpeg_exif(jpeg)).get(0x0112) == 1 and photo_exif_facts(jpeg)["exif"])
    plain = b"\xff\xd8\xff\xe0\x00\x10JFIF\x00\x01\x01\x00\x00\x01\x00\x01\x00\x00\xff\xda\x00\x02\x00\x00\xff\xd9"
    check("JPEG without Exif passes the stored-photo check",
          not photo_exif_facts(plain)["exif"] and not photo_exif_facts(plain)["marker"] and photo_exif_facts(plain)["jpeg"])

    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        lines = ["Spartan synthetic device-acceptance fixtures (not real health data).",
                 "Generated 2026-12-16 00:28:18; set A ends 2026-12-16, set S ends 2026-12-13; timezone label UTC-08:00.",
                 "", "SHA-256:"]
        for rel in fixture_files():
            (root / rel).parent.mkdir(parents=True, exist_ok=True)
            (root / rel).write_text("synthetic %s\n" % rel)
            lines.append("%s  %s" % (sha256(root / rel), rel))
        (root / "FIXTURES.txt").write_text("\n".join(lines) + "\n")
        parsed = parse_fixtures_txt((root / "FIXTURES.txt").read_text())
        check("FIXTURES.txt parser: marker, end days, every hash",
              parsed["synthetic"] and parsed["a_end"] == date(2026, 12, 16) and parsed["s_end"] == date(2026, 12, 13)
              and len(parsed["sha256"]) == len(fixture_files()))
        ok = True
        try:
            verify_fixtures(root)
        except Refuse:
            ok = False
        check("verify_fixtures accepts an untouched set", ok)
        (root / "whoop-A" / WHOOP_FILES[0]).write_text("changed\n")
        try:
            verify_fixtures(root)
            refused = False
        except Refuse:
            refused = True
        check("verify_fixtures refuses a changed file", refused)
        (root / "FIXTURES.txt").write_text("\n".join(["Spartan fixtures"] + lines[1:]) + "\n")
        check("FIXTURES.txt parser: a missing marker is noticed", not parse_fixtures_txt((root / "FIXTURES.txt").read_text())["synthetic"])

    clean = {"files": ["databases/spartan.db", "databases/spartan.db-wal", "files/profileInstalled",
                       "files/datastore/spartan_preferences.preferences_pb", "no_backup/androidx.work.workdb",
                       "cache/spartan.db.lck", "code_cache/startup_agents/x.so"],
             "reminder_jobs": [], "tables": {"reminders": 0, "goals": 0, "audit_events": 1, "android_metadata": 1},
             "audit": [["DATA", "ALL_DATA_DELETED"]], "datastore_keys": ["sample_data_enabled", "demo_seed_completed"],
             "token_entries": None}
    check("erase gates pass an emptied app", all(erase_checks(clean)[0].values()))
    dirty = dict(clean, files=clean["files"] + ["files/profile/profile.jpg", "cache/exports/spartan-export.txt"],
                 reminder_jobs=[{"state_name": "ENQUEUED"}], tables=dict(clean["tables"], reminders=1),
                 audit=[["DATA", "ALL_DATA_DELETED"], ["REMINDER", "SAVED"]],
                 datastore_keys=clean["datastore_keys"] + ["onboarding_complete"], token_entries=["access_token"])
    failed = {k for k, v in erase_checks(dirty)[0].items() if not v}
    check("erase gates trip on a leftover photo, export, reminder job and row, audit row, setting and token",
          failed == {"photo_folder_empty", "exports_empty", "no_reminder_jobs_left", "all_tables_empty",
                     "audit_only_erase_marker", "settings_cleared", "no_token_entries", "no_unexpected_files"})
    check("erase gates fail closed on a missing database or settings file",
          not erase_checks(dict(clean, tables={}, datastore_keys=None))[0]["all_tables_empty"]
          and not erase_checks(dict(clean, datastore_keys=None))[0]["settings_cleared"])
    good = {"entries": ["profile.jpg"], "mode": "600", "jpeg": True, "exif": False, "marker": False}
    check("stored-photo gate passes one private JPEG without EXIF and trips on EXIF, a marker, mode 0644 "
          "or a second file", stored_photo_ok(good) and not any(stored_photo_ok(dict(good, **bad)) for bad in (
              {"exif": True}, {"marker": True}, {"mode": "644"}, {"entries": ["profile.jpg", "x.jpg"]}, {"jpeg": False})))
    check("java_hash matches String.hashCode", java_hash("hello") == 99162322 and java_hash("exercise") == 2056323544)
    pb = bytes.fromhex("0a190a1373616d706c655f646174615f656e61626c6564120208000a190a1364656d6f5f736565645f636f6d706c65746564120208 01".replace(" ", ""))
    check("datastore_keys", datastore_keys(pb) == ["sample_data_enabled", "demo_seed_completed"])
    blob = b"\xab\xef\x00\x01\x00\x00\x00\x02\x03\x00\x00\x00\x07\x00\x04hour\x07\x00\x08exercise\x00\x0breminder_id"
    check("work_data decodes WorkManager input", work_data(blob) == {"hour": 7, "reminder_id": "exercise"})
    recs = spartan_notification_records(SAMPLE_DUMP)
    check("notification filter keeps only com.spartan records and drops the global sections",
          len(recs) == 1 and "listener" not in recs[0] and parse_notification(recs[0])["title"] == "Exercise")
    foreign = SAMPLE_DUMP.replace("pkg=com.spartan user", "pkg=com.example user", 1)
    try:
        spartan_notification_records(foreign)
        stopped = False
    except Fail:
        stopped = True
    check("notification filter refuses a foreign record", stopped)
    log = ("  1797409000.100  568  568 I notification_enqueue: [10207,1,com.spartan,2056323544,null,0,Notification(x),0]\n"
           "  1797409000.200  568  568 I notification_enqueue: [10100,1,com.example.mail,7,null,0,Notification(y),0]\n"
           "  1797408000.000  568  568 I notification_enqueue: [10207,1,com.spartan,1,null,0,Notification(z),0]\n")
    ev = spartan_events(log, 1797408500)
    check("events filter keeps com.spartan lines in the window only", len(ev) == 1 and ev[0]["fields"][3] == "2056323544")
    nodes = parse_nodes('<hierarchy><node text="" content-desc="" class="android.view.View" package="com.spartan" '
                        'selected="true" bounds="[0,2127][255,2337]" /><node text="Today" class="android.widget.TextView" '
                        'package="com.spartan" bounds="[74,2252][181,2297]" /><node text="Insights" package="com.spartan" '
                        'bounds="[333,2252][472,2297]" /><node text="Progress" package="com.spartan" bounds="[600,2252][756,2297]" />'
                        '<node text="You" package="com.spartan" bounds="[919,2252][986,2297]" /><node text="You" '
                        'package="com.spartan" bounds="[42,209][109,254]" /></hierarchy>')
    nav = nav_state(nodes)
    check("nav_state finds the selected tab and ignores a title that repeats a tab name",
          nav and nav["selected"] == "Today" and nav["items"]["You"]["bounds"][1] == 2252 and nav["layout"] == "bar")
    rail = parse_nodes('<hierarchy><node text="You" package="com.spartan" bounds="[200,60][260,100]" />'
                       '<node selected="true" package="com.spartan" bounds="[0,300][160,420]" />'
                       '<node text="Today" package="com.spartan" bounds="[40,380][120,410]" />'
                       '<node text="Insights" package="com.spartan" bounds="[30,500][130,530]" />'
                       '<node text="Progress" package="com.spartan" bounds="[30,620][130,650]" />'
                       '<node text="You" package="com.spartan" bounds="[55,740][105,770]" />'
                       '<node selected="true" package="com.spartan" bounds="[600,900][800,960]" />'
                       '<node text="Insights" package="com.spartan" bounds="[620,910][780,950]" /></hierarchy>')
    nav = nav_state(rail)
    check("nav_state reads a navigation rail and ignores a selected chip named like a tab",
          nav and nav["layout"] == "rail" and nav["selected"] == "Today" and nav["items"]["You"]["bounds"][1] == 740)
    check("nav_state is None on a pushed page", nav_state(parse_nodes(
        '<hierarchy><node text="Reminders" package="com.spartan" bounds="[0,0][300,80]" /></hierarchy>')) is None)
    check("today_header and short_date", today_header(date(2026, 12, 16)) == "Wednesday, Dec 16"
          and HEADER.match("Wednesday, Dec 16").group(1) == HEADER.match("Today \u00b7 Dec 16").group(1) == "Dec 16"
          and short_date(date(2026, 12, 13)) == "Sun, Dec 13")
    check("picker_label", picker_label(datetime(2026, 12, 16, 0, 24, 5, tzinfo=la).timestamp(), la)
          == "Photo taken on Dec 16, 2026, 12:24:05 AM")
    with tempfile.TemporaryDirectory() as tmp:
        with SerialLock("emulator-0", tmp) as first:
            try:
                SerialLock("emulator-0", tmp)
                second = True
            except Refuse:
                second = False
            mode = stat.S_IMODE(os.stat(first.path).st_mode)
        check("the per-serial lock refuses a second run on the same serial", not second)
        check("the lock file is private to its user (0600)", mode == 0o600)
        victim = Path(tmp) / "victim.txt"
        victim.write_text("keep\n")
        (Path(tmp) / "spartan-emulator-acceptance-emulator-1.lock").symlink_to(victim)
        try:
            SerialLock("emulator-1", tmp)
            followed = True
        except Refuse:
            followed = False
        check("the lock refuses a symlink and leaves its target alone", not followed and victim.read_text() == "keep\n")
        os.link(victim, Path(tmp) / "spartan-emulator-acceptance-emulator-2.lock")
        try:
            SerialLock("emulator-2", tmp)
            linked = True
        except Refuse:
            linked = False
        check("the lock refuses a file with a second name (hard link)", not linked and victim.read_text() == "keep\n")

    # A write that hits a real file-size limit after the file is open (Python ignores SIGXFSZ).
    @contextlib.contextmanager
    def file_size_limit(size):
        soft, hard = resource.getrlimit(resource.RLIMIT_FSIZE)
        resource.setrlimit(resource.RLIMIT_FSIZE, (size, hard))
        try:
            yield
        finally:
            resource.setrlimit(resource.RLIMIT_FSIZE, (soft, hard))

    with tempfile.TemporaryDirectory() as tmp:
        dev = Device("emulator-0", tmp)
        dev.write("summary.json", "earlier\n")
        try:
            with file_size_limit(100):
                dev.write("summary.json", "later\n" * 100)
            cut = False
        except OSError:
            cut = True
        check("write: one that fails part-way keeps the earlier file whole and leaves no other file",
              cut and (Path(tmp) / "summary.json").read_text() == "earlier\n" and os.listdir(tmp) == ["summary.json"])

    # guard() on canned property reads (no adb is run): no answer is Fail, another identity is WrongTarget.
    with tempfile.TemporaryDirectory() as tmp:
        dev = Device("emulator-0", tmp)
        props = "[ro.boot.qemu]: [1]\n[ro.boot.qemu.avd_name]: [testavd]\n[persist.sys.locale]: [en-US]\n"

        def answer(code, text):
            def run(args, timeout):
                if args[0] != "shell" or args[1] != "getprop":
                    raise WrongTarget("the guard test ran %r" % (args,))
                return subprocess.CompletedProcess(args, code, text.encode(), b"")
            return run

        def outcome(code, text):
            dev._run = answer(code, text)
            dev.refresh_size = lambda: None
            try:
                dev.guard()
                return "trusted" if dev.trusted else "?"
            except Fail:
                return "Fail"
            except WrongTarget:
                return "WrongTarget"
        had = set(ALLOWED_AVDS)
        ALLOWED_AVDS.add("testavd")
        try:
            check("guard: no answer (adb error, or nothing read) is Fail, not WrongTarget",
                  outcome(1, "") == "Fail" and outcome(0, "") == "Fail" and not dev.trusted)
            check("guard: a device answering without the qemu flag or with another AVD is WrongTarget",
                  outcome(0, props.replace("[1]", "[0]")) == "WrongTarget"
                  and outcome(0, props.replace("testavd", "otheravd")) == "WrongTarget" and not dev.trusted)
            check("guard: the listed emulator is trusted", outcome(0, props) == "trusted")
        finally:
            ALLOWED_AVDS.clear()
            ALLOWED_AVDS.update(had)

    # restore() when adbd is not back from `adb unroot` within the wait (no adb is run): a fake
    # answers like the emulator, then not at all until the wait has timed out, then as back_as (an
    # AVD name), or never (None). With wake_on_getprop=N it stays silent through the wait and the
    # first N-1 property reads after it, and answers as back_as from the Nth.
    class FakeAdbd:
        def __init__(self, back_as, wake_on_getprop=None):
            self.back_as, self.avd, self.up, self.root, self.ran = back_as, "testavd", True, False, []
            self.wake_on_getprop, self.down_getprops = wake_on_getprop, 0

        def run(self, args, timeout):
            self.ran.append(" ".join(args))
            if args[0] == "unroot":
                self.up = self.root = False
            elif args[0] == "wait-for-device":
                if self.back_as and not self.wake_on_getprop:
                    self.up, self.avd = True, self.back_as
                raise Fail("adb wait-for-device timed out after %ss" % timeout)
            elif not self.up:
                self.down_getprops += args[-1] == "getprop"
                if not self.wake_on_getprop or self.down_getprops < self.wake_on_getprop:
                    return subprocess.CompletedProcess(args, 1, b"", b"error: device offline")
                self.up, self.avd = True, self.back_as
            out = {"getprop": props.replace("testavd", self.avd), "id -u": "0\n" if self.root else "2000\n",
                   "date +%s": "%d\n" % round(time.time()), "wm size": "Physical size: 1080x2400\n"}.get(args[-1], "")
            return subprocess.CompletedProcess(args, 0, out.encode(), b"")

    def after_unroot(back_as, how, folder, wake_on_getprop=None):
        """how(device, snapshot) for a snapshot taken unrooted, on a fake rooted since."""
        fake = FakeAdbd(back_as, wake_on_getprop)
        dev = Device("emulator-0", folder)
        dev._run = fake.run
        dev.cleanup_driver_files = dev.airplane = lambda *a: None  # not under test
        dev.guard()
        snap = dev.snapshot()
        fake.root = True
        try:
            return dev, fake, how(dev, snap)
        except (WrongTarget, OSError) as e:
            return dev, fake, e

    def steps(errors):
        return [e.split(":")[0] for e in errors] if isinstance(errors, list) else errors
    had, sleep = set(ALLOWED_AVDS), time.sleep
    ALLOWED_AVDS.add("testavd")
    time.sleep = lambda s: None  # the fake answers at once
    try:
        with tempfile.TemporaryDirectory() as tmp:
            dev, fake, gone = after_unroot(None, Device.restore, Path(tmp) / "gone")
            check("restore: adbd not back after unroot: each later step is skipped as an error, nothing raised",
                  steps(gone) == ["adb root", "screen size", "read-back"] and all("skipped" in e for e in gone[1:])
                  and not dev.trusted)
            ran = len(fake.ran)
            try:
                dev.adb("shell", "true")
                refused = "ran"
            except (Fail, WrongTarget) as e:
                refused = type(e).__name__
            check("adb() on a target that has not passed the check again is Fail and runs nothing",
                  refused == "Fail" and len(fake.ran) == ran)
            dev, fake, back = after_unroot("testavd", Device.restore, Path(tmp) / "back")
            check("restore: adbd back late: the error stays, the later steps and the read-back run",
                  steps(back) == ["adb root"] and dev.trusted
                  and "shell dumpsys battery" in fake.ran[fake.ran.index("unroot"):])
            other = after_unroot("otheravd", Device.restore, Path(tmp) / "other")[2]
            check("restore: adbd back as another device still stops the run (WrongTarget)",
                  isinstance(other, WrongTarget))
            check("restore: that WrongTarget keeps the errors found before it",
                  steps(getattr(other, "restore_errors", None)) == ["adb root", "screen size"]
                  and "stopped" in other.restore_errors[-1])
            final = after_unroot(None, final_restore, Path(tmp) / "final-gone")[2]
            check("final_restore keeps the restore errors and adds that the settings were not read",
                  steps(final)[:3] == steps(gone) and len(final) == 4 and final[3].startswith("settings not read")
                  and not (Path(tmp) / "final-gone" / "settings-after.json").exists())
            final = after_unroot("testavd", final_restore, Path(tmp) / "final-back")[2]
            check("final_restore reads the settings once the target answers again",
                  final == back and (Path(tmp) / "final-back" / "settings-after.json").is_file())
            (Path(tmp) / "final-unwritten" / "settings-after.json").mkdir(parents=True)  # so its write fails
            final = after_unroot("testavd", final_restore, Path(tmp) / "final-unwritten")[2]
            check("final_restore keeps the restore errors and adds that settings-after.json was not written",
                  steps(final) == steps(back) + ["settings-after.json not written"])
            # silent through restore()'s last two steps; only final_restore's own check finds it back
            final = after_unroot("testavd", final_restore, Path(tmp) / "final-late", wake_on_getprop=3)[2]
            check("final_restore checks the target again itself and then reads the settings",
                  steps(final) == steps(gone) and (Path(tmp) / "final-late" / "settings-after.json").is_file())
            final = after_unroot("otheravd", final_restore, Path(tmp) / "final-other", wake_on_getprop=3)[2]
            check("final_restore stops on a target that comes back as another device (WrongTarget)",
                  isinstance(final, WrongTarget)
                  and not (Path(tmp) / "final-other" / "settings-after.json").exists())
            check("final_restore: that WrongTarget keeps the restore errors found before it",
                  steps(getattr(final, "restore_errors", None) or [])[:3] == steps(gone)
                  and "stopped" in final.restore_errors[-1])
            fake = FakeAdbd(None)
            dev = Device("emulator-0", Path(tmp) / "verb-timeout")
            dev._run = fake.run
            dev.guard()

            def unroot_times_out(args, timeout, run=fake.run):
                out = run(args, timeout)
                if args[0] == "unroot":  # adbd restarts, but the call itself was killed
                    raise Fail("adb unroot timed out after %ss" % timeout)
                return out
            dev._run = unroot_times_out
            try:
                dev._restart_adbd("unroot", False)
            except Fail:
                pass
            check("an adbd restart whose own call timed out still leaves the target unchecked",
                  not dev.trusted)

            def run_main(name, scenarios, console, restore_last=final_restore):
                """main() on a fake emulator, printing to console: (exit status or exception, summary.json)."""
                folder, fake = Path(tmp) / name, FakeAdbd("testavd")
                folder.mkdir()
                (folder / "fake.apk").write_bytes(b"PK\x03\x04")
                argv = ["driver", "--serial", "emulator-0", "--avd", "testavd", "--apk", str(folder / "fake.apk"),
                        "--out", str(folder / "out"), "--lock-dir", str(folder), *scenarios]
                handlers = [(s, signal.getsignal(s)) for s in (signal.SIGTERM, signal.SIGHUP)]
                try:
                    with mock.patch.multiple(sys, argv=argv, stdout=console, stderr=console), \
                            mock.patch.multiple(sys.modules[__name__], SCENARIOS=scenarios, SCRUB=[], ADB=None,
                                                find_adb=lambda: "no adb", final_restore=restore_last,
                                                inside_git_work_tree=lambda path: False), \
                            mock.patch.multiple(Device, _run=lambda self, args, timeout: fake.run(args, timeout),
                                                cleanup_driver_files=lambda self: None,  # as in after_unroot
                                                airplane=lambda self, on: None):
                        ended = main()
                except (Exception, SystemExit) as e:
                    ended = e
                finally:
                    for s, handler in handlers:
                        signal.signal(s, handler)
                return ended, json.loads((folder / "out" / "summary.json").read_text())

            reader, writer = os.pipe()
            console = os.fdopen(writer, "w", buffering=1)

            def reader_goes(d, a):
                os.close(reader)
                return {"result": "CAPTURED"}
            ended, kept = run_main("console-closed", {"one": reader_goes, "two": reader_goes}, console)
            with contextlib.suppress(BrokenPipeError):
                console.close()
            check("main: a console that closes stops the run, and summary.json says why and what was asked for",
                  ended == 1 and list(kept["results"]) == ["one"] and kept.get("scenarios") == ["one", "two"]
                  and "BrokenPipeError" in kept.get("stopped", "") and kept["final_restore_errors"] == [])

            limit = contextlib.ExitStack()

            def interrupted(d, snap):  # as SIGTERM ends it, on a disk with no room for the summary
                limit.enter_context(file_size_limit(100))
                raise SystemExit(143)
            console = io.StringIO()
            with limit:
                ended, kept = run_main("interrupted", {"one": lambda d, a: {"result": "CAPTURED"}}, console, interrupted)
            check("main: an interrupted final restore whose summary write fails too prints both and keeps the signal's exit",
                  isinstance(ended, SystemExit) and ended.code == 143 and list(kept["results"]) == ["one"]
                  and "FINAL RESTORE: final restore interrupted by SystemExit(143)" in console.getvalue()
                  and "summary.json not written: [Errno" in console.getvalue())
    finally:
        time.sleep = sleep
        ALLOWED_AVDS.clear()
        ALLOWED_AVDS.update(had)

    # Results over what was measured: a failure always wins; an unmeasured check alone is INCONCLUSIVE.
    check("verdict: all measured and true is PASS", verdict({"a": True, "b": 1}, [])["result"] == "PASS")
    check("verdict: an unmeasured check with the rest true is INCONCLUSIVE",
          verdict({"a": True, "b": None}, [])["result"] == "INCONCLUSIVE")
    check("verdict: a failed check is FAIL even with an unmeasured one",
          verdict({"a": False, "b": None}, [])["failed_checks"] == ["a"]
          and verdict({"a": False, "b": None}, [])["result"] == "FAIL")
    check("verdict: a crash is FAIL even with an unmeasured check",
          verdict({"a": True, "b": None}, ["exit-info: crash"])["result"] == "FAIL")

    before = {"global/auto_time": "1", "airplane": "0", "wifi": "1", "tz": "Zone/One", "root": False,
              "wm_size": "Physical size: 1080x2400\n", "clock_offset_s": 0}
    check("restore read-back: an identical device and a clock within 3 s show no difference",
          snapshot_differences(before, dict(before, clock_offset_s=-2)) == [])
    left = snapshot_differences(before, dict(before, airplane="1", tz="Zone/Two", root=True, clock_offset_s=7))
    check("restore read-back: airplane mode, root, the zone and a clock 7 s off are differences; the zone's name is not repeated",
          len(left) == 4 and not any("Zone/" in x for x in left))
    check("offline: airplane mode on and no default network",
          offline({"airplane_mode_on": "1", "default_network": "none"})
          and not offline({"airplane_mode_on": "1", "default_network": "139"})
          and not offline({"airplane_mode_on": "0", "default_network": "none"}))

    check("png_size reads IHDR", png_size(synthetic_png(3, 2, lambda x, y: b"\0\0\0", tiff_exif(1, "x"))) == (3, 2)
          and png_size(b"not a png") is None)
    shown = '<node text="" content-desc="Photo taken on Dec 16, 2026, 3:14:07\u202fAM" package="com.google.android.providers.media.module" bounds="[0,1409][354,1763]" />' \
        '<node resource-id="com.google.android.providers.media.module:id/icon_thumbnail" package="com.google.android.providers.media.module" bounds="[0,1409][354,1763]" />'
    chrome = '<node text="This app can only access the photos you select" package="com.google.android.providers.media.module" bounds="[248,1013][832,1052]" />' \
        '<node text="Recent" package="com.google.android.providers.media.module" bounds="[0,1262][1080,1409]" />' \
        '<node content-desc="Cancel" package="com.google.android.providers.media.module" bounds="[0,1104][147,1251]" />'
    cloud = shown.replace("3:14:07", "9:01:00").replace("[0,1409][354,1763]", "[362,1409][716,1763]")
    mine = ["Photo taken on Dec 16, 2026, 3:14:07 AM"]

    def picker(xml, labels):
        return picker_contents(parse_nodes("<hierarchy>%s</hierarchy>" % xml), labels)
    check("photo picker: exactly the driver's picture, known texts only",
          picker(chrome + shown, mine)["only_driver_pictures"] and picker(chrome + shown, mine)["unknown_texts"] == 0)
    check("photo picker: a second (cloud) item is refused and counted as foreign",
          not picker(chrome + shown + cloud, mine)["only_driver_pictures"] and picker(chrome + shown + cloud, mine)["foreign_media"])
    check("photo picker: a picker still loading is not foreign, only incomplete",
          not picker(chrome, mine)["foreign_media"])
    check("photo picker: an unlabelled extra thumbnail is refused",
          not picker(chrome + shown + shown.split("/>", 1)[1], mine)["only_driver_pictures"])
    check("photo picker: an empty picker is not the driver's picture", not picker(chrome, mine)["only_driver_pictures"])
    banner = '<node text="Photos from someone@example.com" package="com.google.android.providers.media.module" bounds="[0,1000][1080,1050]" />'
    check("photo picker: an unknown text (an account banner) is counted, so no screenshot",
          picker(chrome + shown + banner, mine)["unknown_texts"] == 1)

    at = datetime(2026, 12, 25, 23, 57, 1, tzinfo=timezone.utc)
    check("reminder time: rounded up to the dial's next fifth minute, across midnight",
          next_fifth_minute(at) == datetime(2026, 12, 26, 0, 0, tzinfo=timezone.utc)
          and next_fifth_minute(at.replace(minute=35, second=0)) == at.replace(minute=35, second=0)
          and next_fifth_minute(at.replace(minute=35)) == at.replace(minute=40, second=0))
    row = ('<node text="" package="com.spartan" class="android.view.View" checkable="true" checked="true" bounds="[53,825][1027,993]" />'
           '<node text="Exercise" package="com.spartan" class="android.widget.TextView" bounds="[106,860][286,914]" />'
           '<node text="%s" package="com.spartan" class="android.widget.TextView" bounds="[106,914][439,959]" />')

    def saved(line):
        found = reminder_row(parse_nodes("<hierarchy>%s</hierarchy>" % (row % line)), "Exercise")
        return found["saved"], found["switch"]["checked"]
    check("reminder row: a 12-hour time, with its narrow space, is read as 24-hour",
          saved("7:35\u202fPM, every day") == (("19:35", "every day"), True) and saved("12:05 AM, weekdays")[0] == ("00:05", "weekdays"))
    check("reminder row: a 24-hour time is read as it stands", saved("07:35, every day")[0] == ("07:35", "every day"))
    check("reminder row: a line without a time is not a saved time", saved("Time for your planned movement.")[0] is None)

    def sheet(at, by="Not tonight"):
        return {"at": at, "closed_by": by}
    check("reflection: one evening showing passes",
          all(reflection_checks({"in_Pacific/Honolulu": [sheet("2026-12-17 22:02:10")]}).values()))
    after_midnight = reflection_checks({"foreground_after_midnight": [sheet("2026-12-17 00:00:41")]})
    check("reflection: a showing after midnight fails 'only in the evening'",
          not after_midnight["reflection_offered_only_in_the_evening"] and after_midnight["reflection_sheet_stays_dismissed"])
    again = reflection_checks({"in_Pacific/Honolulu": [sheet("2026-12-17 22:02:10"), sheet("2026-12-17 22:03:14")],
                               "in_Asia/Tokyo": []})
    check("reflection: showing again on the same local date after 'Not tonight' fails 'stays dismissed'",
          not again["reflection_sheet_stays_dismissed"] and again["reflection_offered_only_in_the_evening"])
    check("reflection: a later watch on the same local date counts too",
          not reflection_checks({"a": [sheet("2026-12-17 22:02:10")], "b": [sheet("2026-12-17 22:40:00")]})[
              "reflection_sheet_stays_dismissed"])
    check("reflection: a showing on the next local date after 'Not tonight' is not a dismissal failure",
          reflection_checks({"in_Pacific/Honolulu": [sheet("2026-12-17 22:02:10")],
                             "in_Asia/Tokyo": [sheet("2026-12-18 19:03:00")]})["reflection_sheet_stays_dismissed"])
    check("reflection: showing again after the app itself took the sheet away is not a dismissal failure",
          reflection_checks({"in_Pacific/Honolulu": [sheet("2026-12-17 22:02:10", "the app"),
                                                     sheet("2026-12-17 22:03:14")]})["reflection_sheet_stays_dismissed"])
    extent = app_extent(parse_nodes('<hierarchy><node package="com.spartan" bounds="[0,0][2400,1080]" />'
                                    '<node package="com.android.systemui" bounds="[0,0][1080,2400]" /></hierarchy>'))
    check("app_extent uses com.spartan's nodes only", extent == [0, 0, 2400, 1080] and is_landscape(2400, 1080))

    for name, ok in results:
        print("%s  %s" % ("ok  " if ok else "FAIL", name))
    failed = [n for n, ok in results if not ok]
    print("%d checks, %d failed" % (len(results), len(failed)))
    return 1 if failed else 0


# ---- main ---------------------------------------------------------------------------------------------
def _terminate(signum, frame):
    raise SystemExit(128 + signum)


def redacted(snap):
    """A snapshot for the evidence: the zone's name is withheld (local times in the evidence still
    show its UTC offset)."""
    out = dict(snap)
    out["tz"] = "(withheld)"
    return out


def final_restore(d, snap):
    """The run's last restore, then the settings read once more into settings-after.json. Returns
    every restore error and difference left; raises WrongTarget like restore()."""
    errors = d.restore(snap)  # includes what its read-back found left
    try:
        if not d.trusted:  # the restore ended without an answer from the target: check again
            d.guard()
        after = d.snapshot()
    except WrongTarget as e:
        e.restore_errors = errors + ["settings not read after the final restore: stopped, %s" % e]
        raise
    except Exception as e:  # includes a target that does not answer
        return errors + ["settings not read after the final restore: %s" % e]
    left = ["not restored: " + x for x in snapshot_differences(snap, after)]
    errors += [x for x in left if x not in errors]
    try:
        d.write("settings-after.json", dict(redacted(after), tz_same_as_before=after["tz"] == snap["tz"],
                                            differences=left))
    except OSError as e:
        errors.append("settings-after.json not written: %s" % e)
    return errors


def main():
    global ADB
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--serial", help="emulator serial, emulator-NNNN (required)")
    ap.add_argument("--avd", action="append", default=[],
                    help="AVD name the emulator must report (ro.boot.qemu.avd_name); repeatable (required)")
    ap.add_argument("--apk", help="release-candidate APK (required)")
    ap.add_argument("--from", dest="from_apk", help="previous build to update from (upgrade)")
    ap.add_argument("--fixtures", help="folder from make_fixtures.py, with FIXTURES.txt (import)")
    ap.add_argument("--out", help="new or empty evidence folder outside any git work tree (required)")
    ap.add_argument("--lock-dir", default=tempfile.gettempdir(),
                    help="folder for the per-serial lock file (default: the system temporary folder, %(default)s)")
    ap.add_argument("--list", action="store_true", help="list scenarios and exit")
    ap.add_argument("--self-test", action="store_true", help="check the pure helpers offline and exit")
    ap.add_argument("scenarios", nargs="*", metavar="SCENARIO", help="scenario names, run in order (see --list)")
    a = ap.parse_args()
    if a.list:
        for name, f in SCENARIOS.items():
            print("%-14s %s" % (name, (f.__doc__ or "").strip().split("\n")[0]))
        return 0
    if a.self_test:
        return self_test()
    missing = [o for o, v in (("--serial", a.serial), ("--avd", a.avd), ("--apk", a.apk), ("--out", a.out)) if not v]
    if missing:
        ap.error("required: %s" % " ".join(missing))
    if not re.fullmatch(r"emulator-\d+", a.serial):
        ap.error("--serial must be an emulator serial (emulator-NNNN)")
    if any(not n.strip() for n in a.avd):
        ap.error("--avd names must not be empty")
    unknown = [s for s in a.scenarios if s not in SCENARIOS]
    if unknown or not a.scenarios:
        ap.error("unknown or missing scenarios %s; choose from %s" % (unknown, list(SCENARIOS)))
    for label, path in (("--apk", a.apk), ("--from", a.from_apk)):
        if path and (not Path(path).is_file() or Path(path).read_bytes()[:4] != b"PK\x03\x04"):
            ap.error("%s %s is not an APK file" % (label, path))
    if "upgrade" in a.scenarios and not a.from_apk:
        ap.error("upgrade needs --from PREVIOUS.apk")
    if "import" in a.scenarios:
        if not a.fixtures:
            ap.error("import needs --fixtures DIR from make_fixtures.py")
        try:
            verify_fixtures(a.fixtures)
        except Refuse as e:
            ap.error("refusing --fixtures: %s" % e)
    if not Path(a.lock_dir).is_dir():
        ap.error("--lock-dir %s is not a folder" % a.lock_dir)
    out = Path(os.path.realpath(a.out))
    if inside_git_work_tree(out):
        ap.error("--out must be outside any git work tree")
    if out.exists() and (not out.is_dir() or any(out.iterdir())):
        ap.error("--out must be a new or empty folder")
    ADB = find_adb()
    if not ADB:
        ap.error("adb not found: set ANDROID_HOME (or ANDROID_SDK_ROOT) or put adb on PATH")
    out.mkdir(parents=True, exist_ok=True)
    ALLOWED_AVDS.update(n.strip() for n in a.avd)
    SCRUB.extend([(str(out), "<out>"), (str(Path(__file__).resolve().parent) + os.sep, ""), (str(Path.home()), "~")])
    signal.signal(signal.SIGTERM, _terminate)
    signal.signal(signal.SIGHUP, _terminate)

    try:
        lock = SerialLock(a.serial, a.lock_dir)
    except Refuse as e:
        print("REFUSING: %s" % scrub(str(e)), file=sys.stderr)
        return 2
    print("lock: %s" % scrub(str(lock.path)), file=sys.stderr, flush=True)
    with lock:
        d0 = Device(a.serial, out)
        try:
            d0.guard()
        except (WrongTarget, Fail) as e:
            print("REFUSING: %s" % e, file=sys.stderr)
            return 2
        summary = {"serial": a.serial, "props": d0.props, "lock": "spartan-emulator-acceptance-%s.lock" % a.serial,
                   "apk": {"name": Path(a.apk).name, "sha256": sha256(a.apk)},
                   "from": {"name": Path(a.from_apk).name, "sha256": sha256(a.from_apk)} if a.from_apk else None,
                   "started": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
                   "scenarios": a.scenarios, "results": {}}
        try:
            snap = d0.snapshot()
        except Fail as e:
            print("REFUSING: could not read the settings to restore later: %s" % e, file=sys.stderr)
            return 2
        d0.write("settings-before.json", redacted(snap))
        aborted = stopped = None
        try:
            for s in a.scenarios:
                d = Device(a.serial, out / s)
                t0 = time.time()
                res = {"result": "ERROR", "error": "interrupted"}
                try:
                    d.guard()
                    res = SCENARIOS[s](d, a)
                except WrongTarget:
                    raise
                except Refuse as e:
                    res = {"result": "ERROR", "refused": scrub(str(e))}
                except Exception as e:
                    res = {"result": "ERROR", "error": scrub("%s: %s" % (type(e).__name__, e)),
                           "trace": scrub(traceback.format_exc()[-1500:])}
                    try:
                        if d.focused() == PKG:  # never capture another app's screen
                            nodes = d.dump()
                            d.shot("error")
                            d.write("error-screen.txt", "\n".join(d.texts(nodes)) + "\n")
                    except Exception:
                        pass
                finally:
                    res["seconds"] = round(time.time() - t0)
                    if d.skipped_shots:
                        res["screenshots_skipped_app_not_in_front"] = d.skipped_shots
                    summary["results"][s] = res
                key = "restore_errors"
                try:  # restore() raises WrongTarget (restoring nothing more) on another device
                    errors = d0.restore(snap)
                    if errors:  # never start a scenario on a device left changed: wait, then once more
                        res[key] = [scrub(x) for x in errors]
                        key = "restore_retry_errors"
                        time.sleep(RESTORE_RETRY_WAIT)
                        errors = d0.restore(snap)
                        if errors:
                            res[key] = [scrub(x) for x in errors]
                            stopped = "the restore after %s did not complete, so no later scenario ran" % s
                except WrongTarget as e:
                    res[key] = [scrub(x) for x in getattr(e, "restore_errors", None) or ["restore stopped: %s" % e]]
                    raise
                try:
                    print("%-14s %s (%ss)" % (s, res["result"], res["seconds"]), flush=True)
                except OSError as e:  # the console has closed; a failed restore stays the reason if there was one
                    stopped = stopped or "the console failed after %s (%s: %s), so no later scenario ran" % (
                        s, type(e).__name__, e)
                if stopped:
                    summary["stopped"] = scrub(stopped)
                d0.write("summary.json", summary)
                if stopped:
                    try:
                        print("STOPPED: %s" % stopped, file=sys.stderr)
                    except OSError:
                        pass
                    break
        except WrongTarget as e:
            aborted = str(e)
            summary["aborted"] = scrub(aborted)
            print("ABORTED: %s" % aborted, file=sys.stderr)
        finally:
            if not aborted:
                try:
                    summary["final_restore_errors"] = [scrub(x) for x in final_restore(d0, snap)]
                except WrongTarget as e:
                    summary["aborted"] = scrub(str(e))
                    errors = getattr(e, "restore_errors", None) or ["restore stopped: %s" % e]
                    summary["final_restore_errors"] = [scrub(x) for x in errors]
                except Exception as e:
                    summary["final_restore_errors"] = [scrub("%s: %s" % (type(e).__name__, e))]
                except BaseException as e:  # SIGTERM, SIGHUP or Ctrl-C: keep a record, then stop
                    summary["final_restore_errors"] = ["final restore interrupted by %r: settings may stay changed" % e]
                    summary["finished"] = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
                    try:
                        d0.write("summary.json", summary)
                    except OSError as unwritten:  # then only the console can say so
                        try:
                            print("FINAL RESTORE: %s" % summary["final_restore_errors"][0], file=sys.stderr)
                            print("summary.json not written: %s" % scrub(str(unwritten)), file=sys.stderr)
                        except OSError:
                            pass
                    raise
            summary["finished"] = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
            try:
                d0.write("summary.json", summary)
            finally:  # after the record, so a closed console cannot cost it, and also when writing it fails
                if not aborted:
                    try:
                        if summary.get("aborted"):
                            print("ABORTED: %s" % summary["aborted"], file=sys.stderr)
                        for x in summary["final_restore_errors"]:
                            print("FINAL RESTORE: %s" % x, file=sys.stderr)
                    except OSError:
                        pass
    results = [r["result"] for r in summary["results"].values()]
    restore_ok = not summary.get("aborted") and not summary.get("stopped") and \
        not summary.get("final_restore_errors") and \
        not any(r.get("restore_errors") for r in summary["results"].values())
    if any(r in ("FAIL", "ERROR") for r in results) or not restore_ok or len(results) < len(a.scenarios):
        return 1
    if any(r == "INCONCLUSIVE" for r in results):
        return 3
    return 0


if __name__ == "__main__":
    sys.exit(main())
