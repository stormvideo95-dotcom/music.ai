"""
Jarvis & co: the Pi plays your queue on a Google Cast speaker (Nest, Chromecast) by itself.

The phone or Mac hands over the queue; from then on the Pi is in charge:
- each song comes from the Pi's own /audio/<id> (same smart cache as the web app)
- when a song ends the Pi starts the next one from YOUR queue, never a random one
- when the queue runs out it continues with songs ranked by your taste
- next / previous / pause / seek / volume from any paired app go through the Pi
So the music keeps going when the app is closed, the phone leaves or the Mac sleeps.

The Pi runs in Docker without access to the network's device search (mDNS), so the apps
tell it which speakers they see (name + IP); the Pi remembers them.
"""

import ipaddress
import json
import os
import threading
import time
import urllib.parse
import uuid

DATA_DIR = os.environ.get("DATA_DIR", "/data")
PORT = int(os.environ.get("PORT", "8765"))
# Optional: how speakers reach the Pi, e.g. http://192.168.1.20:8765 (otherwise learned from the apps)
CAST_BASE_URL = os.environ.get("CAST_BASE_URL", "").rstrip("/")
KNOWN_PATH = os.path.join(DATA_DIR, "cast.json")
TAILSCALE_NET = ipaddress.ip_network("100.64.0.0/10")

_lock = threading.RLock()
_store = {"devices": {}, "piHost": None}
_session = None

# Set by server.py
song_file = None  # song_id -> local path (downloads when needed)
extend_queue = None  # (last_track, recent_ids) -> [tracks]
report_event = None  # (type, track, listened_ms) -> None


def _load():
    try:
        with open(KNOWN_PATH) as fh:
            _store.update(json.load(fh))
    except (OSError, ValueError):
        pass


def _save():
    tmp = KNOWN_PATH + ".tmp"
    with open(tmp, "w") as fh:
        json.dump(_store, fh)
    os.replace(tmp, KNOWN_PATH)


_load()


def _lan_ip(host):
    try:
        ip = ipaddress.ip_address(host)
    except ValueError:
        return None
    if ip.version == 4 and ip.is_private and ip not in TAILSCALE_NET and not str(ip).startswith("172.17."):
        return str(ip)
    return None


def note_pi_host(host):
    """Remember an address of the Pi on the home network (from a request's Host header or an app)."""
    host = (host or "").strip()
    if host.startswith("["):
        return
    ip = _lan_ip(host.rsplit(":", 1)[0] if host.count(":") == 1 else host)
    if ip and _store.get("piHost") != ip:
        with _lock:
            _store["piHost"] = ip
            _save()


def _base_url():
    if CAST_BASE_URL:
        return CAST_BASE_URL
    host = _store.get("piHost")
    return f"http://{host}:{PORT}" if host else None


def remember_devices(devices):
    with _lock:
        for d in devices or []:
            name, host = str(d.get("name") or "").strip(), str(d.get("host") or "").strip()
            if not name or not _lan_ip(host):
                continue
            _store["devices"][name] = {"name": name, "host": host, "port": int(d.get("port") or 8009), "seen": int(time.time())}
        _save()


def list_devices():
    with _lock:
        devices = sorted(_store["devices"].values(), key=lambda d: d["name"].lower())
    return [{"name": d["name"], "host": d["host"], "port": d["port"]} for d in devices]


def _clean_track(t):
    if not isinstance(t, dict) or not t.get("id"):
        return None
    return {
        "id": str(t["id"]),
        "title": str(t.get("title") or ""),
        "artists": [str(a) for a in t.get("artists") or []],
        "album": t.get("album"),
        "duration": int(t.get("duration") or 0),
        "thumbnail": t.get("thumbnail") or f"https://i.ytimg.com/vi/{t['id']}/hqdefault.jpg",
    }


class Session:
    def __init__(self, device, queue, index, position_ms):
        self.device = device
        self.queue = queue
        self.index = index
        self.start_ms = position_ms
        self.cast = None
        self.media = None
        self.url = None
        self.state = "BUFFERING"
        self.position = position_ms / 1000
        self.position_at = time.time()
        self.duration = 0
        self.volume = None
        self.error = None
        self.stopped = False
        self.generation = 0
        self.handled_generation = -1
        self.recent = [t["id"] for t in queue[max(0, index - 20) : index]]
        self.listened_since = time.time()

    # ----- connection -----
    def connect(self):
        import pychromecast
        from pychromecast.models import CastInfo, HostServiceInfo

        info = CastInfo(
            {HostServiceInfo(self.device["host"], self.device["port"])},
            uuid.uuid4(),
            None,
            self.device["name"],
            self.device["host"],
            self.device["port"],
            None,
            None,
        )
        self.cast = pychromecast.get_chromecast_from_cast_info(info, None, tries=2, retry_wait=2, timeout=10)
        self.cast.wait(timeout=20)
        self.media = self.cast.media_controller
        self.media.register_status_listener(self)
        self.cast.register_status_listener(self)

    # pychromecast listener for the receiver (volume)
    def new_cast_status(self, status):
        self.volume = getattr(status, "volume_level", None)

    # pychromecast listener for the media
    def new_media_status(self, status):
        if self.stopped or status is None:
            return
        if status.content_id and self.url and status.content_id != self.url:
            return
        if status.current_time is not None:
            self.position = status.current_time
            self.position_at = time.time()
        if status.duration:
            self.duration = status.duration
        if status.player_state:
            self.state = status.player_state
        if status.player_state == "IDLE" and status.idle_reason in ("FINISHED", "ERROR"):
            with _lock:
                if self.handled_generation == self.generation:
                    return
                self.handled_generation = generation = self.generation
            if status.idle_reason == "FINISHED":
                self._report("complete")
            else:
                self.error = "the speaker could not play this song"
            threading.Thread(target=self._advance, args=(generation,), daemon=True).start()

    def load_media_failed(self, queue_item_id, error_code):
        self.error = f"the speaker refused the song (error {error_code})"

    # ----- playback -----
    def current(self):
        return self.queue[self.index] if 0 <= self.index < len(self.queue) else None

    def position_ms(self):
        pos = self.position
        if self.state == "PLAYING":
            pos += time.time() - self.position_at
        return int(max(0, pos) * 1000)

    def play_index(self, index, start_ms=0):
        with _lock:
            self.generation += 1
            self.index = index
            track = self.current()
            if track is None:
                return
            base = _base_url()
            if not base:
                self.error = "the Pi doesn't know its home address yet; set CAST_BASE_URL"
                return
            self.url = f"{base}/audio/{urllib.parse.quote(track['id'])}"
            self.state = "BUFFERING"
            self.position, self.position_at, self.duration = start_ms / 1000, time.time(), track.get("duration") or 0
            self.listened_since = time.time()
            self.error = None
        # Download first so the speaker gets the whole song right away.
        try:
            if song_file:
                song_file(track["id"])
        except Exception as exc:
            self.error = f"download failed: {str(exc)[:200]}"
        metadata = {
            "metadataType": 3,
            "title": track["title"],
            "artist": ", ".join(track["artists"]),
            "albumName": track.get("album") or "",
            "images": [{"url": track["thumbnail"]}],
        }
        self.media.play_media(
            self.url,
            "audio/mp4",
            title=track["title"],
            thumb=track["thumbnail"],
            current_time=start_ms / 1000 if start_ms else None,
            stream_type="BUFFERED",
            metadata=metadata,
        )
        self.recent = (self.recent + [track["id"]])[-50:]
        threading.Thread(target=self._prefetch, args=(index + 1,), daemon=True).start()

    def _prefetch(self, index):
        if 0 <= index < len(self.queue) and song_file:
            try:
                song_file(self.queue[index]["id"])
            except Exception:
                pass

    def _advance(self, generation):
        if generation != self.generation or self.stopped:
            return
        if self.index + 1 >= len(self.queue):
            self._extend()
        if self.index + 1 < len(self.queue):
            self.play_index(self.index + 1)
        else:
            self.state = "IDLE"

    def _extend(self):
        if not extend_queue or not self.current():
            return
        try:
            more = [t for t in (_clean_track(x) for x in extend_queue(self.current(), self.recent) or []) if t]
        except Exception as exc:
            print(f"[cast] smart continue failed: {exc}", flush=True)
            return
        known = {t["id"] for t in self.queue}
        self.queue.extend(t for t in more if t["id"] not in known)

    def _report(self, kind):
        track = self.current()
        if report_event and track:
            try:
                report_event(kind, track, int((time.time() - self.listened_since) * 1000))
            except Exception:
                pass

    def control(self, action, data):
        if action == "next":
            if self.position_ms() < (self.duration or 0) * 800:
                self._report("skip")
            if self.index + 1 >= len(self.queue):
                self._extend()
            if self.index + 1 < len(self.queue):
                self.play_index(self.index + 1)
        elif action == "previous":
            if self.position_ms() > 5000 or self.index == 0:
                self.media.seek(0)
            else:
                self.play_index(self.index - 1)
        elif action == "pause":
            self.media.pause()
            self.position, self.position_at, self.state = self.position_ms() / 1000, time.time(), "PAUSED"
        elif action == "resume":
            self.media.play()
            self.position_at, self.state = time.time(), "PLAYING"
        elif action == "seek":
            seconds = max(0, int(data.get("positionMs") or 0)) / 1000
            self.media.seek(seconds)
            self.position, self.position_at = seconds, time.time()
        elif action == "jump":
            index = int(data.get("index") or 0)
            if 0 <= index < len(self.queue):
                self.play_index(index)
        elif action == "volume":
            self.cast.set_volume(min(1.0, max(0.0, float(data.get("volume") or 0))))
        elif action == "add":
            # "play next" / "add to queue" while Jarvis is playing
            tracks = [t for t in (_clean_track(x) for x in data.get("tracks") or []) if t]
            at = self.index + 1 if data.get("next") else len(self.queue)
            self.queue[at:at] = tracks
        else:
            raise ValueError("unknown action")

    def stop(self):
        self.stopped = True
        try:
            self.media.stop()
        except Exception:
            pass
        try:
            self.cast.disconnect(timeout=5)
        except Exception:
            pass

    def snapshot(self):
        track = self.current()
        return {
            "device": self.device["name"],
            "track": track,
            "positionMs": self.position_ms(),
            "durationMs": int((self.duration or (track or {}).get("duration") or 0) * 1000),
            "playing": self.state in ("PLAYING", "BUFFERING"),
            "state": self.state,
            "index": self.index,
            "queue": self.queue[self.index + 1 : self.index + 26],
            "volume": self.volume,
            "error": self.error,
            "updatedAt": int(time.time() * 1000),
        }


def play(data):
    """Start playing a queue on a speaker. Returns the new state (raises ValueError on bad input)."""
    global _session
    device = data.get("device") or {}
    remember_devices([device])
    if data.get("piHost"):
        note_pi_host(str(data["piHost"]))
    name = str(device.get("name") or "")
    known = _store["devices"].get(name)
    if not known:
        raise ValueError("unknown speaker")
    queue = [t for t in (_clean_track(x) for x in data.get("queue") or []) if t]
    if not queue:
        raise ValueError("empty queue")
    if not _base_url():
        raise ValueError("the Pi doesn't know its home address yet; set CAST_BASE_URL")
    index = min(max(0, int(data.get("index") or 0)), len(queue) - 1)
    session = Session(dict(known), queue, index, max(0, int(data.get("positionMs") or 0)))
    with _lock:
        old, _session = _session, session
    if old:
        old.stop()
    session.connect()
    threading.Thread(target=session.play_index, args=(index, session.start_ms), daemon=True).start()
    return session.snapshot()


def control(data):
    session = _session
    if not session or session.stopped:
        raise ValueError("nothing is playing on a speaker")
    action = str(data.get("action") or "")
    if action == "stop":
        stop()
        return None
    session.control(action, data)
    return session.snapshot()


def stop():
    global _session
    with _lock:
        session, _session = _session, None
    if session:
        session.stop()


def state():
    session = _session
    return session.snapshot() if session and not session.stopped else None
