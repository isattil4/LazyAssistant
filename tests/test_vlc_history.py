# Domain test suite split from tests/test_server.py.
import copy  # noqa: F401
import html  # noqa: F401
import io  # noqa: F401
import json  # noqa: F401
import logging  # noqa: F401
import os  # noqa: F401
import pathlib  # noqa: F401
import secrets  # noqa: F401
import sys  # noqa: F401
import tempfile  # noqa: F401
import threading  # noqa: F401
import time  # noqa: F401
import types  # noqa: F401
import unittest
import urllib.parse  # noqa: F401
from unittest.mock import MagicMock, patch  # noqa: F401

from tests.test_helpers import (  # noqa: F401
    API_VERSION,
    CERT_FILE,
    KEY_FILE,
    SERVER_VERSION,
    USER_DATA_DIR,
    BaseServerTestCase,
    TlsCertManager,
    _FakeHttpResponse,
    _web_event_subscribers,
    _web_subscribers_lock,
    config_store,
    get_user_data_dir,
    lazy_assistant_server,
    runtime_state,
    server_autostart,
    server_routes_web,
    server_tray,
    server_vlc,
    server_vlc_end_action,
    server_vlc_media,
)


class TestVlcHistoryTests(BaseServerTestCase):
    def test_status_advertises_resume_and_next_episode_capabilities(self):
        auth_headers = {
            "Authorization": "Bearer test_master_token_123456",
            "X-LazyAssistant-Device-Id": "hist-cap-dev",
            "X-LazyAssistant-Device-Name": "Pixel",
        }
        resp = self.client.get(
            "/status",
            headers=auth_headers,
            environ_base={"REMOTE_ADDR": "192.168.1.30"},
        )
        self.assertEqual(resp.status_code, 200)
        body = resp.get_json()
        self.assertTrue(body.get("supports_resume_history"))
        self.assertTrue(body.get("supports_next_episode"))

    def test_watch_history_resume_and_dismiss_flow(self):
        auth_headers = {
            "Authorization": "Bearer test_master_token_123456",
            "X-LazyAssistant-Device-Id": "resume-dev",
            "X-LazyAssistant-Device-Name": "Pixel",
        }
        vlc_payload = {
            "state": "paused",
            "time": 1245,
            "length": 3600,
            "audio_track": 2,
            "subtitle_track": 5,
            "information": {
                "category": {
                    "meta": {
                        "filename": "Severance.S01E01.mkv",
                        "title": "Good News About Hell",
                    }
                }
            },
        }

        with patch("server.vlc._fetch_vlc_http", return_value=(dict(vlc_payload), 200)):
            resp_save = self.client.get(
                "/vlc/status",
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(resp_save.status_code, 200)
            self.assertNotIn("resume_state", resp_save.get_json())

        # Reopening near the start preserves saved timestamp and returns resume_state
        reopen_payload = {
            "state": "playing",
            "time": 4,
            "length": 3600,
            "audio_track": 1,
            "subtitle_track": -1,
            "information": {
                "category": {
                    "meta": {
                        "filename": "Severance.S01E01.mkv",
                        "title": "Good News About Hell",
                    }
                }
            },
        }
        with patch("server.vlc._fetch_vlc_http", return_value=(dict(reopen_payload), 200)):
            resp_reopen = self.client.get(
                "/vlc/status",
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(resp_reopen.status_code, 200)
            body = resp_reopen.get_json()
            rs = body.get("resume_state")
            self.assertIsNotNone(rs)
            self.assertEqual(rs["time_seconds"], 1245)
            self.assertEqual(rs["audio_track_id"], 2)
            self.assertEqual(rs["subtitle_track_id"], 5)

        # POST /vlc/resume applies seek + audio_track + subtitle_track atomically
        sent_cmds = []

        def fake_pool(_port, _pass, fn):
            def send_req(params=None):
                sent_cmds.append(dict(params or {}))
                return {
                    "state": "playing",
                    "time": 1245,
                    "length": 3600,
                    "audio_track": 2,
                    "subtitle_track": 5,
                    "information": reopen_payload["information"],
                }, 200

            return fn(send_req)

        with patch("server.vlc_state._with_pooled_vlc_conn", side_effect=fake_pool):
            resp_resume = self.client.post(
                "/vlc/resume",
                json={},
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(resp_resume.status_code, 200)
            self.assertEqual(
                sent_cmds,
                [
                    {"command": "seek", "val": "1245"},
                    {"command": "audio_track", "val": "2"},
                    {"command": "subtitle_track", "val": "5"},
                ],
            )
            self.assertNotIn("resume_state", resp_resume.get_json())

        # Reopen again cleanly -> test dismiss endpoint
        server_vlc.reset_watch_history_caches_for_tests()
        with patch("server.vlc._fetch_vlc_http", return_value=(dict(reopen_payload), 200)):
            resp_reopen2 = self.client.get(
                "/vlc/status",
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(resp_reopen2.get_json()["resume_state"]["time_seconds"], 1245)

        resp_dismiss = self.client.post(
            "/vlc/resume/dismiss",
            json={},
            headers=auth_headers,
            environ_base={"REMOTE_ADDR": "192.168.1.30"},
        )
        self.assertEqual(resp_dismiss.status_code, 200)
        self.assertEqual(resp_dismiss.get_json().get("status"), "dismissed")

        with patch("server.vlc._fetch_vlc_http", return_value=(dict(reopen_payload), 200)):
            resp_after_dismiss = self.client.get(
                "/vlc/status",
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertNotIn("resume_state", resp_after_dismiss.get_json())

        # Completing >= 95% clears saved time_seconds while retaining tracks
        complete_payload = dict(vlc_payload)
        complete_payload["state"] = "paused"
        complete_payload["time"] = 3500
        server_vlc.record_watch_progress(8080, complete_payload, force_flush=True)
        hist_path = os.path.join(self._tmpdir.name, "vlc_watch_history.json")
        with open(hist_path, "r", encoding="utf-8") as fh:
            saved_entries = json.load(fh)["entries"]
        rec = saved_entries["severance.s01e01.mkv::3600"]
        self.assertEqual(rec["time_seconds"], 0)
        self.assertEqual(rec["audio_track_id"], 2)
        self.assertEqual(rec["subtitle_track_id"], 5)

    def test_next_episode_natural_order_eof_retention_and_browse_annotations(self):
        auth_headers = {
            "Authorization": "Bearer test_master_token_123456",
            "X-LazyAssistant-Device-Id": "ep-dev",
            "X-LazyAssistant-Device-Name": "Pixel",
        }
        series_dir = os.path.join(self._tmpdir.name, "Shows")
        os.makedirs(series_dir, exist_ok=True)
        ep1 = os.path.join(series_dir, "Dark S01E01.mkv")
        ep2 = os.path.join(series_dir, "Dark S01E02.mkv")
        ep10 = os.path.join(series_dir, "Dark S01E10.mkv")
        for p in (ep10, ep1, ep2):
            with open(p, "wb") as fh:
                fh.write(b"video")

        settings = config_store.load_settings()
        settings["vlc_media_folders"] = [series_dir]
        config_store.save_settings(settings)

        # Natural sort must place E02 before E10 and return E02 after E01
        playing_ep1 = {
            "state": "playing",
            "time": 1020,
            "length": 1200,
            "audio_track": 1,
            "information": {
                "category": {
                    "meta": {"filename": "Dark S01E01.mkv", "title": "Secrets"}
                }
            },
        }
        with patch("server.vlc._fetch_vlc_http", return_value=(dict(playing_ep1), 200)):
            resp_status = self.client.get(
                "/vlc/status",
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(resp_status.status_code, 200)
            next_ep = resp_status.get_json().get("next_episode")
            self.assertIsNotNone(next_ep)
            self.assertEqual(next_ep["name"], "Dark S01E02.mkv")
            self.assertEqual(next_ep["episode_label"], "S01E02")
            self.assertFalse(next_ep["is_finished"])

        # Transitioning to stopped at EOF retains finished next_episode
        stopped_eof = {"state": "stopped", "time": 0, "length": 0}
        with patch("server.vlc._fetch_vlc_http", return_value=(dict(stopped_eof), 200)):
            resp_eof = self.client.get(
                "/vlc/status",
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(resp_eof.status_code, 200)
            fin_ep = resp_eof.get_json().get("next_episode")
            self.assertIsNotNone(fin_ep)
            self.assertEqual(fin_ep["name"], "Dark S01E02.mkv")
            self.assertTrue(fin_ep["is_finished"])

        # Browsing folder returns E01, E02, E10 in natural order + resume badge + next_episode
        resp_browse = self.client.get(
            "/vlc/media/browse?folder=" + urllib.parse.quote(series_dir),
            headers=auth_headers,
            environ_base={"REMOTE_ADDR": "192.168.1.30"},
        )
        self.assertEqual(resp_browse.status_code, 200)
        browse_body = resp_browse.get_json()
        names = [e["name"] for e in browse_body["entries"]]
        self.assertEqual(names, ["Dark S01E01.mkv", "Dark S01E02.mkv", "Dark S01E10.mkv"])
        self.assertEqual(browse_body["entries"][0].get("resume_time_seconds"), 1020)
        self.assertEqual(browse_body["next_episode"]["name"], "Dark S01E02.mkv")

    def test_regular_show_direct_playback_mkv_and_deep_allowlist(self):
        auth_headers = {
            "Authorization": "Bearer test_master_token_123456",
            "X-LazyAssistant-Device-Id": "reg-dev",
            "X-LazyAssistant-Device-Name": "Pixel",
        }
        reg_files = [
            "Regular Show S01E01 The Power.mkv",
            "Regular Show S01E02 Just Set Up The Chairs.mkv",
            "Regular Show S01E03 Caffeinated Concert Tickets.mkv",
            "Regular Show S01E04 Death Punchies.mkv",
            "Regular Show S01E05 Free Cake.mkv",
            "Regular Show S01E06 Meat Your Maker.mkv",
            "Regular Show S01E07 Grilled Cheese Deluxe.mkv",
            "Regular Show S01E08 The Unicorns Have Got to Go.mkv",
            "Regular Show S01E09 Prank Callers.mkv",
            "Regular Show S01E10 Don.mkv",
            "Regular Show S01E11 Rigby's Body.mkv",
            "Regular Show S01E12 Mordecai and the Rigbys.mkv",
        ]
        # 1) Direct PC playback with ZERO allowlisted folders, MKV embedded title ("The Power"),
        #    startup length=0, and playlist.json using `"current": ""` + URL-encoded file URI.
        direct_dir = os.path.join(self._tmpdir.name, "DirectPC", "Regular Show")
        forbidden_other = os.path.join(self._tmpdir.name, "PrivateOther")
        os.makedirs(direct_dir, exist_ok=True)
        os.makedirs(forbidden_other, exist_ok=True)
        for fname in reg_files:
            with open(os.path.join(direct_dir, fname), "wb") as fh:
                fh.write(b"mkv")
        unrelated_secret = os.path.join(forbidden_other, "secret.mp4")
        with open(unrelated_secret, "wb") as fh:
            fh.write(b"secret")

        ep1_path = os.path.join(direct_dir, reg_files[0])
        ep2_path = os.path.join(direct_dir, reg_files[1])
        ep1_uri = pathlib.Path(ep1_path).as_uri()

        status_mkv_startup = {
            "state": "playing",
            "time": 0,
            "length": 0,
            "information": {"category": {"meta": {"title": "The Power"}}},
        }
        playlist_empty_current = {
            "ro": "rw",
            "type": "node",
            "children": [
                {
                    "type": "node",
                    "name": "Playlist",
                    "children": [
                        {
                            "type": "leaf",
                            "id": "5",
                            "name": "The Power",
                            "current": "",
                            "uri": ep1_uri,
                        }
                    ],
                }
            ],
        }

        def fake_vlc_fetch(subpath, params=None, vlc_port=8080, vlc_pass="", conn=None):
            if subpath == "playlist.json":
                return dict(playlist_empty_current), 200
            if params and params.get("command") == "in_play":
                return {
                    "state": "playing",
                    "time": 1,
                    "length": 680,
                    "information": {"category": {"meta": {"filename": reg_files[1]}}},
                }, 200
            return dict(status_mkv_startup), 200

        with (
            patch("server.vlc._fetch_vlc_http", side_effect=fake_vlc_fetch),
            patch("server.vlc.check_vlc_http_running", return_value=True),
        ):
            resp = self.client.get(
                "/vlc/status",
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(resp.status_code, 200)
            next_ep = resp.get_json().get("next_episode")
            self.assertIsNotNone(next_ep)
            self.assertEqual(next_ep["name"], "Regular Show S01E02 Just Set Up The Chairs.mkv")
            self.assertEqual(next_ep["episode_label"], "S01E02")
            self.assertFalse(next_ep["is_finished"])

            # Tapping Play Next Episode succeeds for the server-detected sibling S01E02
            open_next = self.client.post(
                "/vlc/open",
                json={"path": next_ep["path"]},
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(open_next.status_code, 200)

            # Unrelated path outside allowlist MUST still be blocked with 403
            open_forbidden = self.client.post(
                "/vlc/open",
                json={"path": unrelated_secret},
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(open_forbidden.status_code, 403)

        # 2) Deep nested folder (> 2 levels under allowlisted root) + URL-encoded meta.filename
        server_vlc.reset_watch_history_caches_for_tests()
        media_root = os.path.join(self._tmpdir.name, "MediaRoot")
        deep_dir = os.path.join(media_root, "Cartoons", "Regular Show", "Season 1")
        os.makedirs(deep_dir, exist_ok=True)
        for fname in reg_files:
            with open(os.path.join(deep_dir, fname), "wb") as fh:
                fh.write(b"mkv")
        settings = config_store.load_settings()
        settings["vlc_media_folders"] = [media_root]
        config_store.save_settings(settings)

        encoded_name = urllib.parse.quote(reg_files[0])
        status_encoded = {
            "state": "playing",
            "time": 12,
            "length": 680,
            "information": {"category": {"meta": {"filename": encoded_name, "title": "The Power"}}},
        }
        with patch("server.vlc._fetch_vlc_http", return_value=(dict(status_encoded), 200)):
            resp_deep = self.client.get(
                "/vlc/status",
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(resp_deep.status_code, 200)
            deep_next = resp_deep.get_json().get("next_episode")
            self.assertIsNotNone(deep_next)
            self.assertEqual(deep_next["name"], "Regular Show S01E02 Just Set Up The Chairs.mkv")
            self.assertEqual(deep_next["episode_label"], "S01E02")

        # 3) HTML-escaped playlist.json URI (e.g. &amp; / &#39; / [i_c]) + stripped meta.title only
        server_vlc.reset_watch_history_caches_for_tests()
        settings = config_store.load_settings()
        settings["vlc_media_folders"] = []
        config_store.save_settings(settings)

        special_dir = os.path.join(self._tmpdir.name, "Shows & Clips [i_c]")
        os.makedirs(special_dir, exist_ok=True)
        ep11_path = os.path.join(special_dir, reg_files[10])  # Rigby's Body.mkv
        ep12_path = os.path.join(special_dir, reg_files[11])  # Mordecai and the Rigbys.mkv
        for p in (ep11_path, ep12_path):
            with open(p, "wb") as fh:
                fh.write(b"mkv")
        escaped_uri = html.escape(pathlib.Path(ep11_path).as_uri(), quote=True)
        escaped_status = {
            "state": "playing",
            "time": 10,
            "length": 680,
            "information": {"category": {"meta": {"title": "Regular Show S01E11"}}},
        }
        escaped_playlist = {
            "type": "node",
            "children": [
                {
                    "type": "leaf",
                    "name": html.escape("Regular Show S01E11 Rigby's Body.mkv", quote=True),
                    "uri": escaped_uri,
                }
            ],
        }

        def fake_escaped_fetch(subpath, params=None, vlc_port=8080, vlc_pass="", conn=None):
            if subpath == "playlist.json":
                return dict(escaped_playlist), 200
            return dict(escaped_status), 200

        with (
            patch("server.vlc._fetch_vlc_http", side_effect=fake_escaped_fetch),
            patch("server.vlc.check_vlc_http_running", return_value=True),
        ):
            resp_esc = self.client.get(
                "/vlc/status",
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(resp_esc.status_code, 200)
            esc_next = resp_esc.get_json().get("next_episode")
            self.assertIsNotNone(esc_next)
            self.assertEqual(esc_next["name"], "Regular Show S01E12 Mordecai and the Rigbys.mkv")
            self.assertEqual(esc_next["episode_label"], "S01E12")

    def test_resume_offer_survives_past_20s_stop_reopen_and_mkv_title_mismatch(self):
        auth_headers = {
            "Authorization": "Bearer test_master_token_123456",
            "X-LazyAssistant-Device-Id": "resume-dev",
            "X-LazyAssistant-Device-Name": "Pixel",
        }
        server_vlc.reset_watch_history_caches_for_tests()

        show_dir = os.path.join(self._tmpdir.name, "DirectPC", "Regular Show")
        os.makedirs(show_dir, exist_ok=True)
        ep1_name = "Regular Show S01E01 The Power.mkv"
        ep1_path = os.path.join(show_dir, ep1_name)
        with open(ep1_path, "wb") as fh:
            fh.write(b"mkv")

        # 1) Save progress where track IDs are only exposed inside information.category["Stream N"]
        mid_status = {
            "state": "playing",
            "time": 420,
            "length": 682,
            "information": {
                "category": {
                    "meta": {"filename": ep1_name, "title": "The Power"},
                    "Stream 0": {"Type": "Video", "id": "0"},
                    "Stream 1": {"Type": "Audio", "id": "2", "selected": "true"},
                    "Stream 3": {"Type": "Subtitle", "id": "4", "selected": "true"},
                }
            },
        }
        server_vlc.record_watch_progress(8080, dict(mid_status))
        server_vlc.flush_pending_watch_history()

        # Stop VLC cleanly
        server_vlc.record_watch_progress(8080, {"state": "stopped", "time": 0, "length": 0})

        # 2) Reopen later with stripped MKV title only (no meta.filename) already at t=25s
        reopen_status = {
            "state": "playing",
            "time": 25,
            "length": 682,
            "information": {"category": {"meta": {"title": "Regular Show S01E01"}}},
        }
        server_vlc.record_watch_progress(8080, dict(reopen_status))
        offer = server_vlc.get_active_resume_state(8080, dict(reopen_status))
        self.assertIsNotNone(offer)
        self.assertEqual(offer["time_seconds"], 420)
        self.assertEqual(offer["audio_track_id"], 2)
        self.assertEqual(offer["subtitle_track_id"], 4)

        # 3) Advance normal playback ticks past old 20s window (t=26 -> 34 -> 42 -> 50 -> 55); prompt must remain
        #    active and saved 420s position on disk must NOT be clobbered by early ticks.
        for tick in (26, 34, 42, 50, 55):
            tick_status = {
                "state": "playing",
                "time": tick,
                "length": 682,
                "information": {"category": {"meta": {"title": "Regular Show S01E01"}}},
            }
            server_vlc.record_watch_progress(8080, tick_status)
            still_offered = server_vlc.get_active_resume_state(8080, tick_status)
            self.assertIsNotNone(still_offered, f"Resume disappeared prematurely at t={tick}")
            self.assertEqual(still_offered["time_seconds"], 420)

        # 4) Execute resume via /vlc/resume, then stop/go offline, and verify reopening offers Resume again
        sent_cmds = []

        def fake_pool(_port, _pass, fn):
            def send_req(params=None):
                sent_cmds.append(dict(params or {}))
                return {
                    "state": "playing",
                    "time": 420,
                    "length": 682,
                    "audio_track": 2,
                    "subtitle_track": 4,
                    "information": reopen_status["information"],
                }, 200

            return fn(send_req)

        with patch("server.vlc_state._with_pooled_vlc_conn", side_effect=fake_pool):
            res = self.client.post(
                "/vlc/resume",
                json={},
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(res.status_code, 200)
            self.assertEqual(
                sent_cmds,
                [
                    {"command": "seek", "val": "420"},
                    {"command": "audio_track", "val": "2"},
                    {"command": "subtitle_track", "val": "4"},
                ],
            )

        self.assertIsNone(server_vlc.get_active_resume_state(8080, dict(reopen_status)))

        # Offline or stopped clears active session so reopening the same file offers Resume again
        offline_payload = {"vlc_offline": True}
        server_vlc.attach_resume_and_next_metadata(8080, offline_payload, http_reachable=False)

        reopen_again = {
            "state": "playing",
            "time": 5,
            "length": 682,
            "information": {"category": {"meta": {"filename": ep1_name}}},
        }
        server_vlc.record_watch_progress(8080, dict(reopen_again))
        reoffered = server_vlc.get_active_resume_state(8080, dict(reopen_again))
        self.assertIsNotNone(reoffered)
        self.assertEqual(reoffered["time_seconds"], 420)

    def test_poll_vlc_watch_history_once_saves_direct_pc_progress_and_flushes_offline(self):
        server_vlc.reset_watch_history_caches_for_tests()
        show_dir = os.path.join(self._tmpdir.name, "DirectPoll")
        os.makedirs(show_dir, exist_ok=True)
        ep_name = "Severance S01E02 Half Loop.mkv"
        ep_path = os.path.join(show_dir, ep_name)
        with open(ep_path, "wb") as fh:
            fh.write(b"mkv")
        ep_uri = pathlib.Path(ep_path).as_uri()

        status_playing = {
            "state": "playing",
            "time": 315,
            "length": 2400,
            "information": {
                "category": {
                    "meta": {"title": "Half Loop"},
                    "Stream 1": {"Type": "Audio", "id": "3", "selected": "true"},
                }
            },
        }
        playlist_payload = {
            "type": "node",
            "children": [{"type": "leaf", "name": "Half Loop", "current": "current", "uri": ep_uri}],
        }

        def fake_poll_fetch(subpath, params=None, vlc_port=8080, vlc_pass="", conn=None):
            if subpath == "playlist.json":
                return dict(playlist_payload), 200
            return dict(status_playing), 200

        with (
            patch("server.vlc.check_vlc_http_running", return_value=True),
            patch("server.vlc._fetch_vlc_http", side_effect=fake_poll_fetch),
        ):
            conn, was_online, resolved_key = server_vlc.poll_vlc_watch_history_once(
                8080,
                vlc_pass="",
                conn=None,
                was_online=False,
                last_resolved_key=None,
            )
            self.assertTrue(was_online)
            self.assertIsNotNone(resolved_key)
            if conn is not None:
                conn.close()

        # Simulate VLC closing offline: dirty watch history must be flushed to disk
        with patch("server.vlc.check_vlc_http_running", return_value=False):
            conn2, was_online2, resolved_key2 = server_vlc.poll_vlc_watch_history_once(
                8080,
                vlc_pass="",
                conn=None,
                was_online=True,
                last_resolved_key=resolved_key,
            )
            self.assertIsNone(conn2)
            self.assertFalse(was_online2)
            self.assertIsNone(resolved_key2)

        # Reopening the episode on disk should find the persisted 315s resume state
        reopen_early = {
            "state": "playing",
            "time": 4,
            "length": 2400,
            "information": {"category": {"meta": {"filename": ep_name}}},
        }
        server_vlc.record_watch_progress(8080, reopen_early)
        resumed = server_vlc.get_active_resume_state(8080, reopen_early)
        self.assertIsNotNone(resumed)
        self.assertEqual(resumed["time_seconds"], 315)
        self.assertEqual(resumed["audio_track_id"], 3)

    def test_first_tick_title_only_mkv_resolves_playlist_and_single_instance_reopen(self):
        auth_headers = {
            "Authorization": "Bearer test_master_token_123456",
            "X-LazyAssistant-Device-Id": "tick1-dev",
            "X-LazyAssistant-Device-Name": "Pixel",
        }
        server_vlc.reset_watch_history_caches_for_tests()
        show_dir = os.path.join(self._tmpdir.name, "FirstTickShow")
        os.makedirs(show_dir, exist_ok=True)
        ep3_name = "Regular Show S01E03 Caffeinated Concert Tickets.mkv"
        ep4_name = "Regular Show S01E04 Death Punchies.mkv"
        ep3_path = os.path.join(show_dir, ep3_name)
        ep4_path = os.path.join(show_dir, ep4_name)
        for p in (ep3_path, ep4_path):
            with open(p, "wb") as fh:
                fh.write(b"mkv")
        ep3_uri = pathlib.Path(ep3_path).as_uri()

        # Save progress under full filename + stripped S01E03 title
        server_vlc.record_watch_progress(
            8080,
            {
                "state": "playing",
                "time": 300,
                "length": 683,
                "information": {"category": {"meta": {"filename": ep3_name, "title": "Regular Show S01E03"}}},
            },
            force_flush=True,
        )
        # Transition through stopped twice at t=0 (verifies stopped->stopped session reset)
        server_vlc.record_watch_progress(8080, {"state": "stopped", "time": 0, "length": 683})
        server_vlc.record_watch_progress(8080, {"state": "stopped", "time": 0, "length": 683})

        # Reopen directly on PC with a completely different embedded title ("Unrelated Tag") and no meta.filename;
        # only playlist.json reveals the file path on Tick 1.
        reopen_tick1 = {
            "state": "playing",
            "time": 1,
            "length": 683,
            "information": {"category": {"meta": {"title": "Unrelated Tag"}}},
        }
        playlist_payload = {
            "type": "node",
            "children": [{"type": "leaf", "name": "Unrelated Tag", "current": "current", "uri": ep3_uri}],
        }

        def fake_fetch(subpath, params=None, vlc_port=8080, vlc_pass="", conn=None):
            if subpath == "playlist.json":
                return dict(playlist_payload), 200
            return dict(reopen_tick1), 200

        with (
            patch("server.vlc._fetch_vlc_http", side_effect=fake_fetch),
            patch("server.vlc.check_vlc_http_running", return_value=True),
        ):
            resp = self.client.get(
                "/vlc/status",
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(resp.status_code, 200)
            body = resp.get_json()
            self.assertIsNotNone(body.get("resume_state"))
            self.assertEqual(body["resume_state"]["time_seconds"], 300)
            self.assertIsNotNone(body.get("next_episode"))
            self.assertEqual(body["next_episode"]["name"], ep4_name)

        # Single-instance VLC reopen: dismiss/resume at t=300, then reopen straight to t=2 without stopped state
        self.client.post(
            "/vlc/resume/dismiss",
            headers=auth_headers,
            environ_base={"REMOTE_ADDR": "192.168.1.30"},
        )
        server_vlc.record_watch_progress(
            8080,
            {
                "state": "playing",
                "time": 300,
                "length": 683,
                "information": {"category": {"meta": {"filename": ep3_name}}},
            },
        )
        reopen_single_instance = {
            "state": "playing",
            "time": 2,
            "length": 683,
            "information": {"category": {"meta": {"filename": ep3_name}}},
        }
        server_vlc.record_watch_progress(8080, reopen_single_instance)
        reoffered = server_vlc.get_active_resume_state(8080, reopen_single_instance)
        self.assertIsNotNone(reoffered)
        self.assertEqual(reoffered["time_seconds"], 300)

    def test_mkv_extensionless_filename_stop_reopen_recents_and_browser_badges(self):
        auth_headers = {
            "Authorization": "Bearer test_master_token_123456",
            "X-LazyAssistant-Device-Id": "reg-resume-dev",
            "X-LazyAssistant-Device-Name": "Pixel",
        }
        server_vlc.reset_watch_history_caches_for_tests()
        settings = config_store.load_settings()
        show_dir = os.path.join(self._tmpdir.name, "Regular Show Season 1")
        os.makedirs(show_dir, exist_ok=True)
        ep1_name = "Regular Show S01E01 The Power.mkv"
        ep2_name = "Regular Show S01E02 Just Set Up The Chairs.mkv"
        ep1_path = os.path.join(show_dir, ep1_name)
        ep2_path = os.path.join(show_dir, ep2_name)
        for p in (ep1_path, ep2_path):
            with open(p, "wb") as fh:
                fh.write(b"mkv")
        settings["vlc_media_folders"] = [show_dir]
        settings["vlc_recent_media"] = []
        config_store.save_settings(settings)

        # Scenario A: Open from File Browser -> VLC immediately returns stopped/empty before MKV starts,
        # then starts playing with stripped extensionless meta.filename ("Regular Show S01E01").
        with (
            patch("server.vlc.check_vlc_http_running", return_value=True),
            patch(
                "server.vlc._fetch_vlc_http",
                return_value=({"state": "stopped", "time": 0, "length": 0}, 200),
            ),
        ):
            open_res = self.client.post(
                "/vlc/open",
                json={"path": ep1_path},
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(open_res.status_code, 200)

        # Play for ~3 minutes (180s), then press Stop
        playing_180 = {
            "state": "playing",
            "time": 180,
            "length": 682,
            "information": {
                "category": {
                    "meta": {"title": "Regular Show S01E01", "filename": "Regular Show S01E01"},
                    "Stream 1": {"Type": "Audio", "id": "1", "selected": "true"},
                }
            },
        }
        server_vlc.record_watch_progress(8080, playing_180)
        server_vlc.record_watch_progress(8080, {"state": "stopped", "time": 0, "length": 0})

        # Browse folder AND Recents tab: BOTH must show Resume 00:03:00 (180s) badge!
        browse_url = f"/vlc/media/browse?folder={urllib.parse.quote(show_dir, safe='')}"
        browse_res = self.client.get(
            browse_url,
            headers=auth_headers,
            environ_base={"REMOTE_ADDR": "192.168.1.30"},
        )
        self.assertEqual(browse_res.status_code, 200)
        browse_json = browse_res.get_json()
        ep1_entry = next(e for e in browse_json["entries"] if e["name"] == ep1_name)
        self.assertEqual(ep1_entry.get("resume_time_seconds"), 180)
        recent_ep1 = next(r for r in browse_json["recent"] if r["name"] == ep1_name)
        self.assertEqual(recent_ep1.get("resume_time_seconds"), 180)

        # Scenario B: Reopen from Recents / File Browser while VLC emits transient stopped status,
        # then first playing tick arrives with stripped extensionless meta.filename -> Resume banner MUST appear!
        with (
            patch("server.vlc.check_vlc_http_running", return_value=True),
            patch(
                "server.vlc._fetch_vlc_http",
                return_value=({"state": "stopped", "time": 0, "length": 0}, 200),
            ),
        ):
            reopen_res = self.client.post(
                "/vlc/open",
                json={"path": ep1_path},
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(reopen_res.status_code, 200)

        reopen_tick = {
            "state": "playing",
            "time": 2,
            "length": 682,
            "information": {
                "category": {
                    "meta": {"title": "Regular Show S01E01", "filename": "Regular Show S01E01"}
                }
            },
        }
        server_vlc.record_watch_progress(8080, dict(reopen_tick))
        with (
            patch("server.vlc.check_vlc_http_running", return_value=True),
            patch("server.vlc._fetch_vlc_http", return_value=(dict(reopen_tick), 200)),
        ):
            status_res = self.client.get(
                "/vlc/status",
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(status_res.status_code, 200)
            status_json = status_res.get_json()
            self.assertIsNotNone(status_json.get("resume_state"))
            self.assertEqual(status_json["resume_state"]["time_seconds"], 180)
            self.assertEqual(status_json["resume_state"]["audio_track_id"], 1)

        # Scenario C: Even if history only had a pathless stripped record ("The Power") and an older 0s exact record,
        # lookup and browse must both prefer the unfinished 180s progress.
        server_vlc.reset_watch_history_caches_for_tests()
        server_vlc.record_watch_progress(
            8080,
            {
                "state": "playing",
                "time": 680,
                "length": 682,
                "information": {"category": {"meta": {"filename": ep1_name}}},
            },
            force_flush=True,
        )
        time.sleep(0.02)
        server_vlc.record_watch_progress(8080, {"state": "stopped", "time": 0, "length": 0})
        server_vlc.record_watch_progress(
            8080,
            {
                "state": "playing",
                "time": 185,
                "length": 682,
                "information": {"category": {"meta": {"title": "The Power", "filename": "The Power"}}},
            },
            force_flush=True,
        )
        server_vlc.record_watch_progress(8080, {"state": "stopped", "time": 0, "length": 0})

        browse_stripped = self.client.get(
            browse_url,
            headers=auth_headers,
            environ_base={"REMOTE_ADDR": "192.168.1.30"},
        ).get_json()
        ep1_stripped_entry = next(e for e in browse_stripped["entries"] if e["name"] == ep1_name)
        self.assertEqual(ep1_stripped_entry.get("resume_time_seconds"), 185)

    def test_seamless_file_switch_never_overwrites_first_file_path(self):
        auth_headers = {
            "Authorization": "Bearer test_master_token_123456",
            "X-LazyAssistant-Device-Id": "switch-dev",
            "X-LazyAssistant-Device-Name": "Pixel",
        }
        server_vlc.reset_watch_history_caches_for_tests()
        settings = config_store.load_settings()
        show_dir = os.path.join(self._tmpdir.name, "SwitchShow")
        os.makedirs(show_dir, exist_ok=True)
        movie1_name = "Movie.mkv"
        movie2_name = "Movie 2.mkv"
        ep1_name = "Regular Show S01E01 The Power.mkv"
        ep2_name = "Regular Show S01E02 Just Set Up The Chairs.mkv"
        paths = {}
        for name in (movie1_name, movie2_name, ep1_name, ep2_name):
            p = os.path.join(show_dir, name)
            with open(p, "wb") as fh:
                fh.write(b"mkv")
            paths[name] = os.path.realpath(p)
        settings["vlc_media_folders"] = [show_dir]
        config_store.save_settings(settings)

        # 1. Play Movie.mkv via /vlc/open up to t=140s (no stop)
        with (
            patch("server.vlc.check_vlc_http_running", return_value=True),
            patch(
                "server.vlc._fetch_vlc_http",
                return_value=(
                    {
                        "state": "playing",
                        "time": 1,
                        "length": 5400,
                        "information": {"category": {"meta": {"filename": movie1_name}}},
                    },
                    200,
                ),
            ),
        ):
            r1 = self.client.post(
                "/vlc/open",
                json={"path": paths[movie1_name]},
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(r1.status_code, 200)

        server_vlc.record_watch_progress(
            8080,
            {
                "state": "playing",
                "time": 140,
                "length": 5400,
                "information": {"category": {"meta": {"filename": movie1_name, "title": "Movie"}}},
            },
            force_flush=True,
        )

        # 2. Switch directly to Movie 2.mkv WITHOUT stopping Movie.mkv first;
        # simulate VLC returning Movie.mkv's status on the synchronous in_play response.
        with (
            patch("server.vlc.check_vlc_http_running", return_value=True),
            patch(
                "server.vlc._fetch_vlc_http",
                return_value=(
                    {
                        "state": "playing",
                        "time": 142,
                        "length": 5400,
                        "information": {"category": {"meta": {"filename": movie1_name, "title": "Movie"}}},
                    },
                    200,
                ),
            ),
        ):
            r2 = self.client.post(
                "/vlc/open",
                json={"path": paths[movie2_name]},
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(r2.status_code, 200)

        # Then Movie 2.mkv begins playing
        server_vlc.record_watch_progress(
            8080,
            {
                "state": "playing",
                "time": 65,
                "length": 5401,
                "information": {"category": {"meta": {"filename": movie2_name, "title": "Movie 2"}}},
            },
            force_flush=True,
        )

        # 3. Also switch directly between S01E01 (with extensionless title) -> S01E02 without stopping
        with (
            patch("server.vlc.check_vlc_http_running", return_value=True),
            patch(
                "server.vlc._fetch_vlc_http",
                return_value=(
                    {
                        "state": "playing",
                        "time": 1,
                        "length": 682,
                        "information": {"category": {"meta": {"filename": ep1_name, "title": "The Power"}}},
                    },
                    200,
                ),
            ),
        ):
            self.assertEqual(
                self.client.post(
                    "/vlc/open",
                    json={"path": paths[ep1_name]},
                    headers=auth_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.30"},
                ).status_code,
                200,
            )

        server_vlc.record_watch_progress(
            8080,
            {
                "state": "playing",
                "time": 210,
                "length": 682,
                "information": {"category": {"meta": {"filename": "Regular Show S01E01", "title": "The Power"}}},
            },
            force_flush=True,
        )

        with (
            patch("server.vlc.check_vlc_http_running", return_value=True),
            patch(
                "server.vlc._fetch_vlc_http",
                return_value=(
                    {
                        "state": "playing",
                        "time": 212,
                        "length": 682,
                        "information": {"category": {"meta": {"filename": "Regular Show S01E01", "title": "The Power"}}},
                    },
                    200,
                ),
            ),
        ):
            self.assertEqual(
                self.client.post(
                    "/vlc/open",
                    json={"path": paths[ep2_name]},
                    headers=auth_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.30"},
                ).status_code,
                200,
            )

        server_vlc.record_watch_progress(
            8080,
            {
                "state": "playing",
                "time": 95,
                "length": 685,
                "information": {"category": {"meta": {"filename": ep2_name, "title": "Just Set Up The Chairs"}}},
            },
            force_flush=True,
        )

        hist_path = os.path.join(os.path.dirname(config_store.settings_file), "vlc_watch_history.json")
        with open(hist_path, "r", encoding="utf-8") as fh:
            entries = json.load(fh)["entries"]

        self.assertEqual(entries[f"{movie1_name.lower()}::5400"]["path"], paths[movie1_name])
        self.assertEqual(entries[f"{movie2_name.lower()}::5401"]["path"], paths[movie2_name])
        self.assertEqual(entries[f"{ep1_name.lower()}::682"]["path"], paths[ep1_name])
        self.assertEqual(entries[f"{ep2_name.lower()}::685"]["path"], paths[ep2_name])

    def test_watch_history_300kb_size_limit_and_smart_pruning(self):
        from server import vlc_history as vh

        self.assertEqual(vh.MAX_WATCH_HISTORY_FILE_BYTES, 300 * 1024)
        entries = {}
        now = time.time()
        long_dir = "/media/" + ("nested_archive_folder/" * 12)
        # Create 850 completed entries and 50 active unfinished entries exceeding 300KB
        for idx in range(850):
            fname = f"Archive Completed Show S01E{idx:04d} Very Long Episode Subtitle_{idx:04d}.mkv"
            entries[f"{fname.lower()}::1200"] = {
                "filename": fname,
                "title": f"Episode {idx}",
                "length_seconds": 1200,
                "time_seconds": 0,
                "path": f"{long_dir}{fname}",
                "updated_at": now - (10000 - idx),
            }
        for idx in range(50):
            fname = f"Active Unfinished Show S02E{idx:03d} Ongoing Episode_{idx:03d}.mkv"
            entries[f"{fname.lower()}::1500"] = {
                "filename": fname,
                "title": f"Ongoing {idx}",
                "length_seconds": 1500,
                "time_seconds": 420 + idx,
                "path": f"{long_dir}{fname}",
                "updated_at": now - (500 - idx),
            }

        raw_bytes = len(json.dumps({"version": 1, "entries": entries}, indent=2).encode("utf-8"))
        self.assertGreater(raw_bytes, vh.MAX_WATCH_HISTORY_FILE_BYTES)

        pruned = vh._prune_entries_to_size_limit(entries)
        pruned_bytes = len(json.dumps({"version": 1, "entries": pruned}, indent=2).encode("utf-8"))
        self.assertLessEqual(pruned_bytes, vh.MAX_WATCH_HISTORY_FILE_BYTES)
        # Active unfinished entries must be preserved before completed ones are dropped
        active_remaining = [k for k in pruned if k.startswith("active unfinished show")]
        self.assertEqual(len(active_remaining), 50)

    def test_new_media_selection_resets_067x_rate_to_1x(self):
        cdata = config_store.load_clients()
        cdata["devices"]["mob-rate"] = {
            "device_id": "mob-rate",
            "name": "RatePhone",
            "role": "admin",
            "token": "mob_tok_rate",
            "paired_at": 1.0,
        }
        config_store.save_clients(cdata)
        mob_headers = {
            "Authorization": "Bearer mob_tok_rate",
            "X-LazyAssistant-Device-Id": "mob-rate",
            "X-LazyAssistant-Device-Name": "RatePhone",
        }

        with server_vlc._vlc_runtime_lock:
            server_vlc._vlc_runtime_state.clear()

        # 1. launch_vlc always includes --rate=1.0
        with (
            patch("server.vlc_desktop._find_vlc_executable", return_value=["/usr/bin/vlc"]),
            patch("server.vlc_desktop.subprocess.Popen", return_value=types.SimpleNamespace(pid=777)) as mock_popen,
            patch("server.vlc_desktop.check_vlc_http_running", return_value=True),
            patch("server.vlc_desktop.bring_vlc_window_to_front", return_value=True),
            patch.object(server_vlc.vlc_event_broker, "notify_command"),
        ):
            launch_res = server_vlc.launch_vlc(vlc_port=8080, vlc_pass="pw")
        self.assertTrue(launch_res["launched"])
        self.assertIn("--rate=1.0", mock_popen.call_args.args[0])

        # 2. /vlc/open resets immediate 0.67x rate to 1.0x via VLC command=rate&val=1
        with tempfile.TemporaryDirectory() as media_dir:
            ep1 = os.path.join(media_dir, "Show.S01E01.mkv")
            ep2 = os.path.join(media_dir, "Show.S01E02.mkv")
            with open(ep1, "wb") as f1, open(ep2, "wb") as f2:
                f1.write(b"mkv1")
                f2.write(b"mkv2")
            st = config_store.load_settings()
            st["vlc_media_folders"] = [media_dir]
            config_store.save_settings(st)

            seen_cmds = []

            def fake_open_http(subpath, params=None, vlc_port=8080, vlc_pass="", conn=None):
                cmd = (params or {}).get("command")
                if cmd:
                    seen_cmds.append((cmd, (params or {}).get("val")))
                if cmd == "in_play":
                    return {
                        "state": "playing",
                        "time": 1,
                        "length": 600,
                        "rate": 0.67,
                        "information": {"category": {"meta": {"filename": "Show.S01E01.mkv"}}},
                    }, 200
                if cmd == "rate":
                    return {
                        "state": "playing",
                        "time": 1,
                        "length": 600,
                        "rate": 1,
                        "information": {"category": {"meta": {"filename": "Show.S01E01.mkv"}}},
                    }, 200
                return {"state": "playing", "rate": 1}, 200

            with (
                patch("server.vlc.check_vlc_http_running", return_value=True),
                patch("server.vlc._fetch_vlc_http", side_effect=fake_open_http),
                patch.object(server_vlc.vlc_event_broker, "notify_command"),
            ):
                r_open = self.client.post(
                    "/vlc/open",
                    json={"path": ep1},
                    headers=mob_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.40"},
                )
            self.assertEqual(r_open.status_code, 200)
            self.assertEqual(r_open.get_json()["rate"], 1)
            self.assertIn(("rate", "1"), seen_cmds)

            # 3. Delayed 0.67x when VLC initializes new input after in_play is caught by follow-up status poll
            seen_cmds.clear()

            def fake_delayed_http(subpath, params=None, vlc_port=8080, vlc_pass="", conn=None):
                cmd = (params or {}).get("command")
                if cmd:
                    seen_cmds.append((cmd, (params or {}).get("val")))
                if cmd == "in_play":
                    return {"state": "stopped", "time": 0, "length": 0, "rate": 1}, 200
                if cmd == "rate":
                    return {
                        "state": "playing",
                        "time": 1,
                        "length": 650,
                        "rate": 1,
                        "information": {"category": {"meta": {"filename": "Show.S01E02.mkv"}}},
                    }, 200
                return {
                    "state": "playing",
                    "time": 1,
                    "length": 650,
                    "rate": 0.67,
                    "information": {"category": {"meta": {"filename": "Show.S01E02.mkv"}}},
                }, 200

            with (
                patch("server.vlc.check_vlc_http_running", return_value=True),
                patch("server.vlc._fetch_vlc_http", side_effect=fake_delayed_http),
                patch.object(server_vlc.vlc_event_broker, "notify_command"),
            ):
                r_open2 = self.client.post(
                    "/vlc/open",
                    json={"path": ep2},
                    headers=mob_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.40"},
                )
                self.assertEqual(r_open2.status_code, 200)
                self.assertNotIn(("rate", "1"), seen_cmds)

                r_status = self.client.get(
                    "/vlc/status",
                    headers=mob_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.40"},
                )
                self.assertEqual(r_status.status_code, 200)
                self.assertEqual(r_status.get_json()["rate"], 1)
                self.assertIn(("rate", "1"), seen_cmds)

        # 4. Playlist item selection (pl_play) resets 0.67x to 1.0x, while explicit user rate command is preserved
        seen_pl_cmds = []

        def fake_pl_http(subpath, params=None, vlc_port=8080, vlc_pass="", conn=None):
            cmd = (params or {}).get("command")
            if cmd:
                seen_pl_cmds.append((cmd, (params or {}).get("val")))
            if cmd == "pl_play":
                return {
                    "state": "playing",
                    "time": 0,
                    "length": 500,
                    "rate": 0.67,
                    "information": {"category": {"meta": {"filename": "Track2.mkv"}}},
                }, 200
            if cmd == "rate":
                val = float((params or {}).get("val") or 1)
                return {
                    "state": "playing",
                    "time": 10,
                    "length": 500,
                    "rate": val,
                    "information": {"category": {"meta": {"filename": "Track2.mkv"}}},
                }, 200
            return {"state": "playing", "rate": 0.5}, 200

        with (
            patch("server.vlc._fetch_vlc_http", side_effect=fake_pl_http),
            patch.object(server_vlc.vlc_event_broker, "notify_command"),
        ):
            r_pl = self.client.post(
                "/vlc/command",
                json={"command": "pl_play", "id": "4"},
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(r_pl.status_code, 200)
            self.assertEqual(r_pl.get_json()["rate"], 1)
            self.assertIn(("rate", "1"), seen_pl_cmds)

            seen_pl_cmds.clear()
            r_user_rate = self.client.post(
                "/vlc/command",
                json={"command": "rate", "val": "0.5"},
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(r_user_rate.status_code, 200)
            self.assertEqual(r_user_rate.get_json()["rate"], 0.5)
            self.assertEqual(seen_pl_cmds, [("rate", "0.5")])

    def test_vlc_queue_folder_and_clear_resume_endpoints(self):
        auth_headers = {
            "Authorization": "Bearer test_master_token_123456",
            "X-LazyAssistant-Device-Id": "vlc-batch-dev",
            "X-LazyAssistant-Device-Name": "Pixel",
        }
        server_vlc.reset_watch_history_caches_for_tests()
        with tempfile.TemporaryDirectory() as media_dir:
            vid1 = os.path.join(media_dir, "Ep01.mkv")
            vid2 = os.path.join(media_dir, "Ep10.mp4")
            vid_sub = os.path.join(media_dir, "Ep02.mp4")
            aud1 = os.path.join(media_dir, "Score.flac")
            sub1 = os.path.join(media_dir, "Ep01.srt")
            for p in (vid1, vid2, vid_sub, aud1, sub1):
                with open(p, "wb") as fh:
                    fh.write(b"media")

            st = config_store.load_settings()
            orig_folders = list(st.get("vlc_media_folders") or [])
            st["vlc_media_folders"] = [media_dir]
            config_store.save_settings(st)

            try:
                enqueued_cmds = []

                def fake_enqueue_http(subpath, params=None, vlc_port=8080, vlc_pass="", conn=None):
                    cmd = (params or {}).get("command")
                    if cmd == "in_enqueue":
                        enqueued_cmds.append((params or {}).get("input", ""))
                    return {"state": "playing", "length": 600, "time": 5}, 200

                with (
                    patch("server.vlc.check_vlc_http_running", return_value=True),
                    patch("server.vlc_pool._fetch_vlc_http", side_effect=fake_enqueue_http),
                    patch("server.vlc._fetch_vlc_http", side_effect=fake_enqueue_http),
                    patch.object(server_vlc.vlc_event_broker, "notify_command"),
                ):
                    q_resp = self.client.post(
                        "/vlc/media/queue-folder",
                        json={"path": media_dir, "media_kind": "video"},
                        headers=auth_headers,
                        environ_base={"REMOTE_ADDR": "192.168.1.30"},
                    )
                    self.assertEqual(q_resp.status_code, 200)
                    q_json = q_resp.get_json()
                    self.assertEqual(q_json["queued_count"], 3)
                    # Natural sort order: Ep01, Ep02, Ep10 (not Ep10 before Ep02; audio & srt excluded)
                    queued_names = [urllib.parse.unquote(u).rsplit("/", 1)[-1] for u in enqueued_cmds]
                    self.assertEqual(queued_names, ["Ep01.mkv", "Ep02.mp4", "Ep10.mp4"])

                # Disallowed path returns 403
                bad_q = self.client.post(
                    "/vlc/media/queue-folder",
                    json={"path": self._tmpdir.name, "media_kind": "all"},
                    headers=auth_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.30"},
                )
                self.assertEqual(bad_q.status_code, 403)

                # Record watch progress then clear via /vlc/resume/clear
                server_vlc.record_watch_progress(
                    8080,
                    {
                        "state": "playing",
                        "time": 240,
                        "length": 600,
                        "information": {"category": {"meta": {"filename": "Ep01.mkv", "title": "Ep01"}}},
                    },
                    force_flush=True,
                )
                before_browse = self.client.get(
                    f"/vlc/media/browse?folder={urllib.parse.quote(media_dir)}",
                    headers=auth_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.30"},
                ).get_json()
                ep1_before = next(e for e in before_browse["entries"] if e["name"] == "Ep01.mkv")
                self.assertEqual(ep1_before.get("resume_time_seconds"), 240)

                with patch.object(server_vlc.vlc_event_broker, "notify_command"):
                    clr_resp = self.client.post(
                        "/vlc/resume/clear",
                        json={"target": vid1, "filename": "Ep01.mkv", "title": "Ep01"},
                        headers=auth_headers,
                        environ_base={"REMOTE_ADDR": "192.168.1.30"},
                    )
                self.assertEqual(clr_resp.status_code, 200)
                self.assertGreaterEqual(clr_resp.get_json()["cleared_count"], 1)

                after_browse = self.client.get(
                    f"/vlc/media/browse?folder={urllib.parse.quote(media_dir)}",
                    headers=auth_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.30"},
                ).get_json()
                ep1_after = next(e for e in after_browse["entries"] if e["name"] == "Ep01.mkv")
                self.assertFalse(ep1_after.get("resume_time_seconds"))
            finally:
                st_restore = config_store.load_settings()
                st_restore["vlc_media_folders"] = orig_folders
                config_store.save_settings(st_restore)


if __name__ == "__main__":
    unittest.main()
