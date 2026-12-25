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


class TestVlcControlTests(BaseServerTestCase):
    def test_execute_vlc_subtitle_scale_reuses_single_http_connection(self):
        mock_conn = MagicMock()
        mock_conn.getresponse.side_effect = [
            _FakeHttpResponse(200, {"state": "playing", "title": "Sample"}),
            _FakeHttpResponse(200, {"state": "playing", "title": "Sample"}),
            _FakeHttpResponse(200, {"state": "playing", "title": "Sample"}),
            _FakeHttpResponse(200, {"state": "playing", "title": "Sample"}),
        ]

        with patch("server.vlc_state.http.client.HTTPConnection", return_value=mock_conn) as mock_http_cls, \
             patch("server.vlc_state.time.sleep") as mock_sleep:
            data, code = server_vlc._execute_vlc_subtitle_scale(130, 8080, "vlcpass")

        self.assertEqual(code, 200)
        self.assertEqual(data["sub_text_scale"], 130)
        # Single persistent HTTPConnection for reset + 3 steps
        mock_http_cls.assert_called_once_with("127.0.0.1", 8080, timeout=3.5)
        self.assertEqual(mock_conn.request.call_count, 4)

        requested_paths = [call.args[1] for call in mock_conn.request.call_args_list]
        self.assertIn("val=subtitle-text-scale-normal", requested_paths[0])
        for step_path in requested_paths[1:]:
            self.assertIn("val=subtitle-text-scale-up", step_path)

        mock_conn.close.assert_called_once()
        self.assertEqual(mock_sleep.call_count, 3)

    def test_vlc_stream_signature_detects_case_insensitive_stream_selection_changes(self):
        before = {
            "information": {
                "category": {
                    "Stream 2": {"Type": "Subtitle", "Language": "English"}
                }
            }
        }
        after = {
            "information": {
                "category": {
                    "Stream 2": {"Type": "Subtitle", "Language": "English", "Selected": "Yes"}
                }
            }
        }
        self.assertNotEqual(
            server_vlc._vlc_stream_signature(before),
            server_vlc._vlc_stream_signature(after),
        )

    def test_fetch_vlc_http_reuses_pooled_connection_and_recovers_stale(self):
        with server_vlc._VLC_POOL_LOCK:
            server_vlc._VLC_CONN_POOLS.clear()

        conn1 = MagicMock()
        resp1 = _FakeHttpResponse(200, {"state": "playing"})
        resp1.will_close = False
        resp2 = _FakeHttpResponse(200, {"state": "paused"})
        resp2.will_close = False
        conn1.getresponse.side_effect = [resp1, resp2]

        with patch("server.vlc_state.http.client.HTTPConnection", return_value=conn1) as mock_http_cls:
            d1, c1 = server_vlc._fetch_vlc_http("status.json", vlc_port=18080, vlc_pass="")
            d2, c2 = server_vlc._fetch_vlc_http("status.json", vlc_port=18080, vlc_pass="")

        self.assertEqual((c1, d1["state"]), (200, "playing"))
        self.assertEqual((c2, d2["state"]), (200, "paused"))
        mock_http_cls.assert_called_once_with("127.0.0.1", 18080, timeout=3.5)
        self.assertEqual(conn1.request.call_count, 2)
        conn1.close.assert_not_called()

        # Simulate stale pooled socket failing on request -> transparent reconnect
        conn1.request.side_effect = OSError("broken pipe")
        conn_fresh = MagicMock()
        resp3 = _FakeHttpResponse(200, {"state": "stopped"})
        resp3.will_close = True
        conn_fresh.getresponse.return_value = resp3

        with patch("server.vlc_state.http.client.HTTPConnection", return_value=conn_fresh):
            d3, c3 = server_vlc._fetch_vlc_http("status.json", vlc_port=18080, vlc_pass="")

        self.assertEqual((c3, d3["state"]), (200, "stopped"))
        conn1.close.assert_called_once()
        conn_fresh.close.assert_called_once()

    def test_vlc_status_reports_multiple_instances_and_orphaned_http_warning(self):
        server_vlc._VLC_INSTANCE_CACHE.clear()
        auth_headers = {
            "Authorization": "Bearer test_master_token_123456",
            "X-LazyAssistant-Device-Id": "vlc-diag-dev",
            "X-LazyAssistant-Device-Name": "Pixel",
        }

        with patch("server.vlc_desktop._count_vlc_processes_and_owner", return_value=(2, 4321)):
            with patch(
                "server.vlc._fetch_vlc_http",
                return_value=({"state": "playing", "time": 10, "length": 100, "volume": 256}, 200),
            ):
                resp_ok = self.client.get("/vlc/status", headers=auth_headers, environ_base={"REMOTE_ADDR": "192.168.1.30"})
                self.assertEqual(resp_ok.status_code, 200)
                ok_json = resp_ok.get_json()
                self.assertEqual(ok_json["vlc_instance_count"], 2)
                self.assertEqual(ok_json["vlc_port"], 8080)
                self.assertIn("2 VLC windows detected", ok_json["vlc_instance_warning"])
                self.assertIn("PID 4321", ok_json["vlc_instance_warning"])

            with patch(
                "server.vlc._fetch_vlc_http",
                return_value=({"error": "Cannot reach VLC at 127.0.0.1:8080"}, 502),
            ):
                resp_down = self.client.get(
                    "/vlc/status", headers=auth_headers, environ_base={"REMOTE_ADDR": "192.168.1.30"}
                )
                self.assertEqual(resp_down.status_code, 502)
                down_json = resp_down.get_json()
                self.assertEqual(down_json["vlc_instance_count"], 2)
                self.assertIn("none is listening on HTTP port 8080", down_json["vlc_instance_warning"])
                self.assertEqual(down_json["error"], down_json["vlc_instance_warning"])

    def test_vlc_end_action_modes_repeat_warning_and_triggers(self):
        # 1. after_track warns when Repeat One is on and triggers + pauses on track change
        track_one = {
            "state": "playing",
            "length": 120,
            "repeat": True,
            "loop": False,
            "information": {"category": {"meta": {"title": "Episode 1", "filename": "ep1.mkv"}}},
        }
        snap = server_vlc.arm_vlc_end_action(
            action="sleep",
            mode="after_track",
            vlc_port=8080,
            vlc_pass="",
            grace_seconds=30,
            current_data=track_one,
            start_watcher=False,
        )
        self.assertTrue(snap["armed"])
        self.assertEqual(snap["action"], "sleep")
        self.assertEqual(snap["mode"], "after_track")
        self.assertIn("Repeat One", snap["warning"])

        # Same track continuing playback must NOT trigger
        self.assertFalse(server_vlc._evaluate_vlc_end_action(8080, "", track_one, 200, dispatch_countdown=False))

        # Switching to Episode 2 under after_track must trigger and send pl_pause
        track_two = {
            "state": "playing",
            "length": 135,
            "repeat": False,
            "loop": False,
            "information": {"category": {"meta": {"title": "Episode 2", "filename": "ep2.mkv"}}},
        }
        with patch("server.vlc._fetch_vlc_http", return_value=({"state": "paused"}, 200)) as mock_fetch:
            self.assertTrue(server_vlc._evaluate_vlc_end_action(8080, "", track_two, 200, dispatch_countdown=False))
            mock_fetch.assert_called_once_with(
                "status.json", params={"command": "pl_pause"}, vlc_port=8080, vlc_pass=""
            )
        self.assertEqual(server_vlc.get_vlc_end_action_state()["countdown_remaining"], 30)

        # 2. after_playlist must NOT trigger on track change, only when playback stops
        server_vlc.cancel_vlc_end_action()
        server_vlc.arm_vlc_end_action(
            action="shutdown",
            mode="after_playlist",
            vlc_port=8080,
            vlc_pass="",
            grace_seconds=25,
            current_data=track_one,
            start_watcher=False,
        )
        self.assertFalse(server_vlc._evaluate_vlc_end_action(8080, "", track_two, 200, dispatch_countdown=False))
        stopped_payload = {"state": "stopped", "length": 0}
        self.assertTrue(server_vlc._evaluate_vlc_end_action(8080, "", stopped_payload, 200, dispatch_countdown=False))
        self.assertEqual(server_vlc.get_vlc_end_action_state()["countdown_remaining"], 25)

    def test_vlc_end_action_mobile_and_web_routes_admin_guard(self):
        cdata = config_store.load_clients()
        cdata["devices"]["guest-dev-1"] = {
            "device_id": "guest-dev-1",
            "name": "Guest Phone",
            "role": "guest",
            "token": "guest_tok_abc",
            "paired_at": 1.0,
        }
        cdata["devices"]["admin-dev-1"] = {
            "device_id": "admin-dev-1",
            "name": "Admin Phone",
            "role": "admin",
            "token": "admin_tok_xyz",
            "paired_at": 1.0,
        }
        config_store.save_clients(cdata)

        guest_headers = {
            "Authorization": "Bearer guest_tok_abc",
            "X-LazyAssistant-Device-Id": "guest-dev-1",
            "X-LazyAssistant-Device-Name": "Guest Phone",
        }
        admin_headers = {
            "Authorization": "Bearer admin_tok_xyz",
            "X-LazyAssistant-Device-Id": "admin-dev-1",
            "X-LazyAssistant-Device-Name": "Admin Phone",
        }

        guest_resp = self.client.post(
            "/vlc/end-action",
            json={"action": "sleep", "mode": "after_playlist"},
            headers=guest_headers,
            environ_base={"REMOTE_ADDR": "192.168.1.40"},
        )
        self.assertEqual(guest_resp.status_code, 403)

        with patch(
            "server.vlc._fetch_vlc_http",
            return_value=(
                {"state": "playing", "length": 300, "information": {"category": {"meta": {"title": "Movie"}}}},
                200,
            ),
        ), patch.object(server_vlc.vlc_event_broker, "ensure_watching"):
            arm_resp = self.client.post(
                "/vlc/end-action",
                json={"action": "sleep", "mode": "after_track", "grace_seconds": 30},
                headers=admin_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
        self.assertEqual(arm_resp.status_code, 200)
        self.assertTrue(arm_resp.get_json()["end_action"]["armed"])

        get_resp = self.client.get(
            "/vlc/end-action", headers=guest_headers, environ_base={"REMOTE_ADDR": "192.168.1.40"}
        )
        self.assertEqual(get_resp.status_code, 200)
        self.assertEqual(get_resp.get_json()["action"], "sleep")

        web_cancel = self.client.post(
            "/api/web/vlc/end-action/cancel",
            headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        self.assertEqual(web_cancel.status_code, 200)
        self.assertFalse(web_cancel.get_json()["vlc_end_action"]["armed"])

    def test_vlc_media_folder_allowlist_browse_open_and_traversal_block(self):
        cdata = config_store.load_clients()
        cdata["devices"]["mob-1"] = {
            "device_id": "mob-1",
            "name": "Phone",
            "role": "admin",
            "token": "mob_tok_1",
            "paired_at": 1.0,
        }
        config_store.save_clients(cdata)
        mob_headers = {
            "Authorization": "Bearer mob_tok_1",
            "X-LazyAssistant-Device-Id": "mob-1",
            "X-LazyAssistant-Device-Name": "Phone",
        }

        with tempfile.TemporaryDirectory() as media_root, tempfile.TemporaryDirectory() as forbidden_dir:
            sub_dir = os.path.join(media_root, "SciFi")
            os.makedirs(sub_dir, exist_ok=True)
            movie_path = os.path.join(sub_dir, "Arrival.mkv")
            audio_path = os.path.join(sub_dir, "Soundtrack.flac")
            playlist_path = os.path.join(sub_dir, "Queue.m3u8")
            sub_path = os.path.join(sub_dir, "Arrival.en.srt")
            notes_path = os.path.join(sub_dir, "readme.txt")
            secret_path = os.path.join(forbidden_dir, "secret.mp4")
            secret_sub_path = os.path.join(forbidden_dir, "secret.srt")
            with open(movie_path, "wb") as f:
                f.write(b"fake-mkv")
            with open(audio_path, "wb") as f:
                f.write(b"fake-flac")
            with open(playlist_path, "w", encoding="utf-8") as f:
                f.write("#EXTM3U\n")
            with open(sub_path, "w", encoding="utf-8") as f:
                f.write("1\n00:00:01,000 --> 00:00:03,000\nHello\n")
            with open(notes_path, "w", encoding="utf-8") as f:
                f.write("ignored")
            with open(secret_path, "wb") as f:
                f.write(b"secret")
            with open(secret_sub_path, "w", encoding="utf-8") as f:
                f.write("1\n00:00:01,000 --> 00:00:02,000\nSecret\n")

            # Add allowlisted folder via web dashboard
            add_resp = self.client.post(
                "/api/web/vlc/folders/add",
                json={"path": media_root},
                headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
                environ_base={"REMOTE_ADDR": "127.0.0.1"},
            )
            self.assertEqual(add_resp.status_code, 200)
            self.assertEqual(len(add_resp.get_json()["vlc_media_folders"]), 1)

            # Root browse returns pinned folder
            root_resp = self.client.get(
                "/vlc/media/browse", headers=mob_headers, environ_base={"REMOTE_ADDR": "192.168.1.40"}
            )
            self.assertEqual(root_resp.status_code, 200)
            self.assertEqual(len(root_resp.get_json()["folders"]), 1)

            # Browse inside SciFi filters out .txt and classifies video, audio, subtitle, playlist
            sub_resp = self.client.get(
                f"/vlc/media/browse?folder={urllib.parse.quote(sub_dir)}",
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(sub_resp.status_code, 200)
            entries = sub_resp.get_json()["entries"]
            self.assertEqual(
                {e["name"]: e["media_kind"] for e in entries},
                {
                    "Arrival.en.srt": "subtitle",
                    "Arrival.mkv": "video",
                    "Queue.m3u8": "playlist",
                    "Soundtrack.flac": "audio",
                },
            )

            # Opening a subtitle via /vlc/open directly must be rejected cleanly
            open_sub_resp = self.client.post(
                "/vlc/open",
                json={"path": sub_path},
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(open_sub_resp.status_code, 400)

            # Loading a subtitle outside allowlist is blocked with 403
            forbidden_sub_resp = self.client.post(
                "/vlc/subtitle/load",
                json={"path": secret_sub_path},
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(forbidden_sub_resp.status_code, 403)

            # Loading a non-subtitle file on /vlc/subtitle/load is rejected with 400
            bad_sub_ext = self.client.post(
                "/vlc/subtitle/load",
                json={"path": movie_path},
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(bad_sub_ext.status_code, 400)

            # Loading a subtitle when VLC is stopped / no media playing returns 409
            with patch("server.vlc._fetch_vlc_http", return_value=({"state": "stopped"}, 200)):
                no_media_resp = self.client.post(
                    "/vlc/subtitle/load",
                    json={"path": sub_path},
                    headers=mob_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.40"},
                )
            self.assertEqual(no_media_resp.status_code, 409)
            self.assertIn("no media playing", no_media_resp.get_json()["error"].lower())

            # Simulate user having previously disabled subtitles (-1), then loading an external subtitle while playing
            server_vlc._record_vlc_command(8080, {"command": "subtitle_track", "val": -1}, data={"state": "playing"})
            initial_with_embedded_sub = {
                "state": "playing",
                "length": 120,
                "information": {
                    "category": {
                        "Stream 3": {"Type": "Subtitle", "id": "3", "Language": "Spanish", "selected": "false"},
                    }
                },
            }
            poll_with_new_sub = {
                "state": "playing",
                "length": 120,
                "information": {
                    "category": {
                        "Stream 3": {"Type": "Subtitle", "id": "3", "Language": "Spanish", "selected": "false"},
                        "Stream 4": {"Type": "Subtitle", "id": "4", "Description": "Arrival.en.srt"},
                    }
                },
            }
            selected_sub_status = {
                "state": "playing",
                "length": 120,
                "information": {
                    "category": {
                        "Stream 3": {"Type": "Subtitle", "id": "3", "Language": "Spanish", "selected": "false"},
                        "Stream 4": {"Type": "Subtitle", "id": "4", "Description": "Arrival.en.srt"},
                    }
                },
            }
            with patch(
                "server.vlc._fetch_vlc_http",
                side_effect=[
                    (initial_with_embedded_sub, 200),
                    ({"state": "playing"}, 200),
                    (poll_with_new_sub, 200),
                    (selected_sub_status, 200),
                ],
            ) as mock_sub_http, patch.object(server_vlc.vlc_event_broker, "notify_command") as mock_notify:
                load_sub_resp = self.client.post(
                    "/vlc/subtitle/load",
                    json={"path": sub_path},
                    headers=mob_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.40"},
                )
            self.assertEqual(load_sub_resp.status_code, 200)
            load_json = load_sub_resp.get_json()
            self.assertEqual(load_json["loaded_subtitle"], "Arrival.en.srt")
            self.assertEqual(load_json["loaded_subtitle_track_id"], 4)
            self.assertEqual(load_json["subtitle_track"], 4)
            self.assertEqual(load_json["information"]["category"]["Stream 4"]["selected"], "true")
            self.assertEqual(load_json["information"]["category"]["Stream 3"]["selected"], "false")
            addsub_call = mock_sub_http.call_args_list[1]
            self.assertEqual(addsub_call.kwargs["params"]["command"], "addsubtitle")
            self.assertEqual(addsub_call.kwargs["params"]["val"], os.path.realpath(sub_path))
            select_call = mock_sub_http.call_args_list[3]
            self.assertEqual(select_call.kwargs["params"], {"command": "subtitle_track", "val": "4"})
            mock_notify.assert_called_once()

            # Fallback: if native path yields no new track (e.g. VLC 4.x URI-only), retry with file:/// URI
            with patch("server.vlc_media.time.sleep"), patch(
                "server.vlc._fetch_vlc_http",
                side_effect=[
                    (initial_with_embedded_sub, 200),
                    (initial_with_embedded_sub, 200),
                    *([(initial_with_embedded_sub, 200)] * 8),
                    (poll_with_new_sub, 200),
                    (selected_sub_status, 200),
                ],
            ) as mock_fb_http:
                fb_sub_resp = self.client.post(
                    "/vlc/subtitle/load",
                    json={"path": sub_path},
                    headers=mob_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.40"},
                )
            self.assertEqual(fb_sub_resp.status_code, 200)
            self.assertEqual(mock_fb_http.call_args_list[1].kwargs["params"]["val"], os.path.realpath(sub_path))
            self.assertTrue(mock_fb_http.call_args_list[10].kwargs["params"]["val"].startswith("file:///"))

            # VLC query builder must percent-encode spaces as %20 (not '+') and support multi-option params
            from server.vlc_pool import _build_vlc_query

            q_sub = _build_vlc_query({"command": "addsubtitle", "val": r"C:\My Movies\Arrival (2016).srt"})
            self.assertIn("My%20Movies", q_sub)
            self.assertNotIn("+", q_sub)
            q_multi = _build_vlc_query({
                "command": "in_play",
                "input": "file:///C:/My%20Movies/film.mkv",
                "option": ["sub-file=C:\\My Movies\\sub.srt", "start-time=42"],
            })
            self.assertIn("option=sub-file", q_multi)
            self.assertIn("option=start-time%3D42", q_multi)
            self.assertNotIn("+", q_multi)

            # Fallback: if addsubtitle fails across all candidates (e.g. VLC 3.x make_uri bug), reload current playlist item with sub-file
            playlist_with_current = {
                "ro": "rw",
                "children": [
                    {
                        "type": "node",
                        "name": "Playlist",
                        "children": [
                            {
                                "type": "leaf",
                                "id": "5",
                                "name": "Arrival.mkv",
                                "uri": "file:///movies/Arrival.mkv",
                                "current": "current",
                            }
                        ],
                    }
                ],
            }
            paused_before = dict(initial_with_embedded_sub, state="paused", time=125)
            with patch("server.vlc_media.time.sleep"), patch(
                "server.vlc._fetch_vlc_http",
                side_effect=[
                    (paused_before, 200),
                    (paused_before, 200),
                    *([(paused_before, 200)] * 8),
                    (paused_before, 200),
                    *([(paused_before, 200)] * 8),
                    (playlist_with_current, 200),
                    (poll_with_new_sub, 200),
                    (poll_with_new_sub, 200),
                    (selected_sub_status, 200),
                ],
            ) as mock_reload_http:
                reload_resp = self.client.post(
                    "/vlc/subtitle/load",
                    json={"path": sub_path},
                    headers=mob_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.40"},
                )
            self.assertEqual(reload_resp.status_code, 200)
            in_play_call = mock_reload_http.call_args_list[20]
            self.assertEqual(in_play_call.kwargs["params"]["command"], "in_play")
            self.assertEqual(in_play_call.kwargs["params"]["input"], "file:///movies/Arrival.mkv")
            self.assertEqual(
                in_play_call.kwargs["params"]["option"],
                [f"sub-file={os.path.realpath(sub_path)}", "start-time=125"],
            )
            self.assertEqual(mock_reload_http.call_args_list[21].kwargs["params"], {"command": "pl_forcepause"})
            self.assertEqual(
                mock_reload_http.call_args_list[22].kwargs["params"],
                {"command": "subtitle_track", "val": "4"},
            )

            # Fail closed with 422 if VLC never adds a new subtitle stream (never claim false success)
            with patch("server.vlc_media.time.sleep"), patch(
                "server.vlc._fetch_vlc_http",
                return_value=(initial_with_embedded_sub, 200),
            ):
                failed_sub_resp = self.client.post(
                    "/vlc/subtitle/load",
                    json={"path": sub_path},
                    headers=mob_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.40"},
                )
            self.assertEqual(failed_sub_resp.status_code, 422)
            self.assertIn("did not add subtitle", failed_sub_resp.get_json()["error"].lower())

            # Path traversal outside allowlist must be blocked with 403
            traversal = os.path.join(media_root, "..", os.path.basename(forbidden_dir))
            bad_browse = self.client.get(
                f"/vlc/media/browse?folder={urllib.parse.quote(traversal)}",
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(bad_browse.status_code, 403)

            bad_open = self.client.post(
                "/vlc/open",
                json={"path": secret_path},
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(bad_open.status_code, 403)

            # file:// scheme in url field must be rejected with 400
            bad_scheme = self.client.post(
                "/vlc/open",
                json={"url": "file:///etc/passwd"},
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(bad_scheme.status_code, 400)

            # Open HTTP stream URL when VLC HTTP is running -> calls in_play & records recent
            with patch("server.vlc.check_vlc_http_running", return_value=True), patch(
                "server.vlc._fetch_vlc_http", return_value=({"state": "playing"}, 200)
            ) as mock_vlc_http, patch.object(server_vlc.vlc_event_broker, "notify_command"):
                stream_resp = self.client.post(
                    "/vlc/open",
                    json={"url": "https://streams.videolan.org/streams/mp4/sample.mp4"},
                    headers=mob_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.40"},
                )
            self.assertEqual(stream_resp.status_code, 200)
            called_params = mock_vlc_http.call_args.kwargs["params"]
            self.assertEqual(called_params["command"], "in_play")
            self.assertEqual(called_params["input"], "https://streams.videolan.org/streams/mp4/sample.mp4")

            # Remove allowlisted folder (also tolerates trailing slash / IPv4-mapped IPv6 localhost)
            rem_resp = self.client.post(
                "/api/web/vlc/folders/remove",
                json={"path": media_root + os.sep},
                headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
                environ_base={"REMOTE_ADDR": "::ffff:127.0.0.1"},
            )
            self.assertEqual(rem_resp.status_code, 200)
            self.assertEqual(rem_resp.get_json()["vlc_media_folders"], [])

            # Removing a deleted/missing folder stored in settings still cleans it out
            st = config_store.load_settings()
            st["vlc_media_folders"] = ["/tmp/nonexistent_media_dir_99999"]
            config_store.save_settings(st)
            rem_missing = self.client.post(
                "/api/web/vlc/folders/remove",
                json={"path": "/tmp/nonexistent_media_dir_99999"},
                headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
                environ_base={"REMOTE_ADDR": "127.0.0.1"},
            )
            self.assertEqual(rem_missing.status_code, 200)
            self.assertEqual(rem_missing.get_json()["vlc_media_folders"], [])

            # /api/web/state exposes fresh csrf_token only on localhost
            state_resp = self.client.get("/api/web/state", environ_base={"REMOTE_ADDR": "127.0.0.1"})
            self.assertEqual(state_resp.status_code, 200)
            self.assertEqual(state_resp.get_json()["csrf_token"], runtime_state.dashboard_csrf_token)

    def test_vlc_launch_and_av_sync_delay_aspect_crop_commands(self):
        cdata = config_store.load_clients()
        cdata["devices"]["mob-2"] = {
            "device_id": "mob-2",
            "name": "Phone2",
            "role": "admin",
            "token": "mob_tok_2",
            "paired_at": 1.0,
        }
        config_store.save_clients(cdata)
        mob_headers = {
            "Authorization": "Bearer mob_tok_2",
            "X-LazyAssistant-Device-Id": "mob-2",
            "X-LazyAssistant-Device-Name": "Phone2",
        }

        mock_proc = unittest.mock.MagicMock(pid=43210)
        with patch("server.vlc_desktop._find_vlc_executable", return_value=[r"C:\Program Files\VideoLAN\VLC\vlc.exe"]), patch(
            "server.vlc_desktop.subprocess.Popen", return_value=mock_proc
        ) as mock_popen, patch("server.vlc_desktop.check_vlc_http_running", return_value=True), patch(
            "server.vlc_desktop.bring_vlc_window_to_front", return_value=True
        ) as mock_bring:
            launch_resp = self.client.post(
                "/vlc/launch",
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
        self.assertEqual(launch_resp.status_code, 200)
        self.assertTrue(launch_resp.get_json()["launched"])
        spawned_args = mock_popen.call_args.args[0]
        self.assertIn("--extraintf=http", spawned_args)
        self.assertIn("--one-instance", spawned_args)
        mock_bring.assert_called_once_with(preferred_pid=43210, wait_timeout=1.5)

        # Audio delay step +100ms, subtitle delay step -50ms, aspectratio=16:9, key=crop
        with patch(
            "server.vlc_state._fetch_vlc_http",
            return_value=({"state": "playing", "length": 500, "information": {"category": {"meta": {"title": "Film"}}}}, 200),
        ) as mock_http, patch.object(server_vlc.vlc_event_broker, "notify_command"):
            r_audio = self.client.get(
                "/vlc/command?command=audiodelay_ms&delta=100",
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(r_audio.status_code, 200)
            self.assertEqual(r_audio.get_json()["audio_delay_ms"], 100)
            self.assertEqual(mock_http.call_args.kwargs["params"]["command"], "audiodelay")
            self.assertEqual(mock_http.call_args.kwargs["params"]["val"], "0.100")

            r_sub = self.client.get(
                "/vlc/command?command=subdelay_ms&delta=-50",
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(r_sub.status_code, 200)
            self.assertEqual(r_sub.get_json()["subtitle_delay_ms"], -50)

            r_aspect = self.client.get(
                "/vlc/command?command=aspectratio&val=16:9",
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(r_aspect.status_code, 200)
            self.assertEqual(r_aspect.get_json()["aspect_ratio"], "16:9")

            r_crop = self.client.get(
                "/vlc/command?command=key&val=crop",
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(r_crop.status_code, 200)
            self.assertNotEqual(r_crop.get_json()["crop_ratio"], "Default")

    def test_web_vlc_folder_picker_endpoint(self):
        with tempfile.TemporaryDirectory() as picked_dir:
            # 1. Cancelled dialog returns cancelled=True without modifying folders
            with patch("server.vlc.pick_media_folder_dialog", return_value=None):
                cancel_resp = self.client.post(
                    "/api/web/vlc/folders/pick",
                    headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
                    environ_base={"REMOTE_ADDR": "127.0.0.1"},
                )
            self.assertEqual(cancel_resp.status_code, 200)
            self.assertTrue(cancel_resp.get_json()["cancelled"])

            # 2. Chosen folder is automatically added to allowlist
            with patch("server.vlc.pick_media_folder_dialog", return_value=picked_dir):
                ok_resp = self.client.post(
                    "/api/web/vlc/folders/pick",
                    headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
                    environ_base={"REMOTE_ADDR": "127.0.0.1"},
                )
            self.assertEqual(ok_resp.status_code, 200)
            ok_data = ok_resp.get_json()
            self.assertFalse(ok_data["cancelled"])
            self.assertIn(os.path.realpath(picked_dir), ok_data["vlc_media_folders"])

            # 3. Headless unavailable dialog returns 501 with picker_unavailable flag
            with patch("server.vlc.pick_media_folder_dialog", side_effect=RuntimeError("no display")):
                err_resp = self.client.post(
                    "/api/web/vlc/folders/pick",
                    headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
                    environ_base={"REMOTE_ADDR": "127.0.0.1"},
                )
            self.assertEqual(err_resp.status_code, 501)
            self.assertTrue(err_resp.get_json()["picker_unavailable"])

            # 4. Direct call to pick_media_folder_dialog() exercises Windows PowerShell & Linux branches (verifies sys import)
            fake_win_proc = unittest.mock.MagicMock(returncode=0, stdout=f"{picked_dir}\n", stderr="")
            with patch.object(server_vlc_media.sys, "platform", "win32"), patch(
                "server.vlc_media.shutil.which", side_effect=lambda name: "powershell.exe" if name == "powershell" else None
            ), patch("server.vlc_media.subprocess.run", return_value=fake_win_proc) as mock_run:
                win_chosen = server_vlc.pick_media_folder_dialog()
            self.assertEqual(win_chosen, picked_dir)
            ps_args = mock_run.call_args.args[0]
            ps_cmd = ps_args[-1]
            self.assertIn("-NonInteractive", ps_args)
            self.assertEqual(mock_run.call_args.kwargs.get("stdin"), server_vlc_media.subprocess.DEVNULL)
            self.assertIn("System.Windows.Forms", ps_cmd)
            self.assertIn("System.Drawing", ps_cmd)
            self.assertIn("CenterScreen", ps_cmd)
            self.assertIn("ShowInTaskbar = $true", ps_cmd)
            self.assertNotIn("-32000", ps_cmd)

            # PowerShell failure falls back to subprocess tkinter (never in-thread tk.Tk())
            ps_fail = unittest.mock.MagicMock(returncode=1, stdout="", stderr="ps blocked")
            tk_ok = unittest.mock.MagicMock(returncode=0, stdout=f"{picked_dir}\n", stderr="")
            with patch.object(server_vlc_media.sys, "platform", "win32"), patch(
                "server.vlc_media.shutil.which", side_effect=lambda name: "powershell.exe" if name == "powershell" else None
            ), patch("server.vlc_media.subprocess.run", side_effect=[ps_fail, tk_ok]) as mock_fb_run:
                fb_chosen = server_vlc.pick_media_folder_dialog()
            self.assertEqual(fb_chosen, picked_dir)
            self.assertEqual(mock_fb_run.call_count, 2)

            # Concurrent folder picker call while lock is held returns clear 400 error instead of stacking dialogs
            server_vlc_media._FOLDER_PICK_LOCK.acquire()
            try:
                busy_resp = self.client.post(
                    "/api/web/vlc/folders/pick",
                    headers={"X-CSRF-Token": runtime_state.dashboard_csrf_token},
                    environ_base={"REMOTE_ADDR": "127.0.0.1"},
                )
                self.assertEqual(busy_resp.status_code, 400)
                self.assertIn("already open", busy_resp.get_json()["error"])
            finally:
                server_vlc_media._FOLDER_PICK_LOCK.release()

            fake_linux_cancel = unittest.mock.MagicMock(returncode=1, stdout="", stderr="")
            with patch.object(server_vlc_media.sys, "platform", "linux"), patch(
                "server.vlc_media.os.name", "posix"
            ), patch("server.vlc_media.subprocess.run", return_value=fake_linux_cancel):
                self.assertIsNone(server_vlc.pick_media_folder_dialog())

    def test_vlc_aspect_ratio_default_and_crop_reset(self):
        cdata = config_store.load_clients()
        cdata["devices"]["mob-ar"] = {
            "device_id": "mob-ar",
            "name": "PhoneAR",
            "role": "admin",
            "token": "mob_tok_ar",
            "paired_at": 1.0,
        }
        config_store.save_clients(cdata)
        mob_headers = {
            "Authorization": "Bearer mob_tok_ar",
            "X-LazyAssistant-Device-Id": "mob-ar",
            "X-LazyAssistant-Device-Name": "PhoneAR",
        }

        # 1. Setting aspectratio=default must send val="" to VLC HTTP (not "default")
        with patch(
            "server.vlc_state._fetch_vlc_http",
            return_value=({"state": "playing", "aspectratio": "", "information": {"category": {"meta": {"title": "Film"}}}}, 200),
        ) as mock_http, patch.object(server_vlc.vlc_event_broker, "notify_command"):
            resp = self.client.get(
                "/vlc/command?command=aspectratio&val=default",
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
        self.assertEqual(resp.status_code, 200)
        self.assertEqual(resp.get_json()["aspect_ratio"], "default")
        self.assertEqual(mock_http.call_args.kwargs["params"], {"command": "aspectratio", "val": ""})

        # 2. If VLC ignores empty val="" and keeps "16:9", fallback steps key=aspect-ratio until default
        with patch(
            "server.vlc_state._fetch_vlc_http",
            side_effect=[
                ({"state": "playing", "aspectratio": "16:9", "information": {"category": {"meta": {"title": "Film"}}}}, 200),
                ({"state": "playing", "aspectratio": "4:3", "information": {"category": {"meta": {"title": "Film"}}}}, 200),
                ({"state": "playing", "aspectratio": "", "information": {"category": {"meta": {"title": "Film"}}}}, 200),
            ],
        ) as mock_http_fb, patch("server.vlc_state.time.sleep"), patch.object(server_vlc.vlc_event_broker, "notify_command"):
            resp_fb = self.client.get(
                "/vlc/command?command=aspectratio&val=default",
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
        self.assertEqual(resp_fb.status_code, 200)
        self.assertEqual(resp_fb.get_json()["aspect_ratio"], "default")
        self.assertEqual(mock_http_fb.call_count, 3)
        self.assertEqual(
            mock_http_fb.call_args_list[1].kwargs["params"],
            {"command": "key", "val": "aspect-ratio"},
        )

        # 3. Cycle crop twice (step=2 -> "16:9"), then crop_reset must step remaining 9 times back to "Default"
        with patch(
            "server.vlc_state._fetch_vlc_http",
            return_value=({"state": "playing", "information": {"category": {"meta": {"title": "Film"}}}}, 200),
        ) as mock_crop_http, patch("server.vlc_state.time.sleep"), patch.object(server_vlc.vlc_event_broker, "notify_command"):
            for _ in range(2):
                c_resp = self.client.get(
                    "/vlc/command?command=key&val=crop",
                    headers=mob_headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.40"},
                )
                self.assertEqual(c_resp.status_code, 200)
            self.assertEqual(c_resp.get_json()["crop_ratio"], "16:9")

            mock_crop_http.reset_mock()
            reset_resp = self.client.get(
                "/vlc/command?command=crop_reset",
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(reset_resp.status_code, 200)
            self.assertEqual(reset_resp.get_json()["crop_ratio"], "Default")
            self.assertEqual(mock_crop_http.call_count, len(server_vlc._CROP_CYCLE_LABELS) - 2)
            for call in mock_crop_http.call_args_list:
                self.assertEqual(call.kwargs["params"], {"command": "key", "val": "crop"})
            self.assertEqual(server_vlc._CROP_CYCLE_LABELS[-3:], ("5:3", "5:4", "1:1"))

    def test_vlc_recent_media_cap_and_removal(self):
        cdata = config_store.load_clients()
        cdata["devices"]["mob-rec"] = {
            "device_id": "mob-rec",
            "name": "PhoneRec",
            "role": "admin",
            "token": "mob_tok_rec",
            "paired_at": 1.0,
        }
        config_store.save_clients(cdata)
        mob_headers = {
            "Authorization": "Bearer mob_tok_rec",
            "X-LazyAssistant-Device-Id": "mob-rec",
            "X-LazyAssistant-Device-Name": "PhoneRec",
        }

        for idx in range(1, 7):
            server_vlc.record_recent_media(
                target=f"https://example.com/stream_{idx}.m3u8",
                name=f"Stream {idx}",
                media_type="stream",
            )

        browse_resp = self.client.get(
            "/vlc/media/browse",
            headers=mob_headers,
            environ_base={"REMOTE_ADDR": "192.168.1.40"},
        )
        self.assertEqual(browse_resp.status_code, 200)
        recent = browse_resp.get_json()["recent"]
        self.assertEqual(len(recent), 4)
        self.assertEqual([item["name"] for item in recent], ["Stream 6", "Stream 5", "Stream 4", "Stream 3"])

        # Remove one item
        rem_one = self.client.post(
            "/vlc/media/recent/remove",
            json={"target": "https://example.com/stream_5.m3u8", "media_type": "stream"},
            headers=mob_headers,
            environ_base={"REMOTE_ADDR": "192.168.1.40"},
        )
        self.assertEqual(rem_one.status_code, 200)
        rem_list = rem_one.get_json()["recent"]
        self.assertEqual([item["name"] for item in rem_list], ["Stream 6", "Stream 4", "Stream 3"])

        # Clear all items
        rem_all = self.client.post(
            "/vlc/media/recent/remove",
            json={"clear_all": True},
            headers=mob_headers,
            environ_base={"REMOTE_ADDR": "192.168.1.40"},
        )
        self.assertEqual(rem_all.status_code, 200)
        self.assertEqual(rem_all.get_json()["recent"], [])

    def test_bring_vlc_window_to_front_platforms(self):
        import server.vlc_desktop as server_vlc_desktop

        # Windows retries briefly until VLC window appears and succeeds on match
        with patch.object(server_vlc_desktop.sys, "platform", "win32"), patch(
            "server.vlc_desktop._bring_vlc_window_to_front_windows", side_effect=[False, True]
        ) as mock_win_front, patch("server.vlc_desktop.time.sleep"):
            self.assertTrue(server_vlc.bring_vlc_window_to_front(preferred_pid=9001, wait_timeout=0.5))
        self.assertEqual(mock_win_front.call_count, 2)
        mock_win_front.assert_called_with(preferred_pid=9001)

        # Windows launch_vlc configures STARTF_USESHOWWINDOW + SW_SHOWMAXIMIZED (3)
        fake_si = types.SimpleNamespace(dwFlags=0, wShowWindow=0)
        with patch.object(server_vlc_desktop.os, "name", "nt"), patch.object(
            server_vlc_desktop.subprocess, "STARTUPINFO", return_value=fake_si, create=True
        ), patch.object(
            server_vlc_desktop.subprocess, "STARTF_USESHOWWINDOW", 1, create=True
        ), patch(
            "server.vlc_desktop._find_vlc_executable", return_value=["C:\\VLC\\vlc.exe"]
        ), patch(
            "server.vlc_desktop.subprocess.Popen", return_value=types.SimpleNamespace(pid=4321)
        ) as mock_popen, patch(
            "server.vlc_desktop.check_vlc_http_running", return_value=True
        ), patch(
            "server.vlc_desktop.bring_vlc_window_to_front", return_value=True
        ), patch.object(server_vlc.vlc_event_broker, "notify_command"):
            launch_res = server_vlc.launch_vlc(vlc_port=8080, vlc_pass="pass")
        self.assertTrue(launch_res["launched"])
        self.assertEqual(mock_popen.call_args.kwargs["startupinfo"].wShowWindow, 3)

        # macOS calls osascript to activate & zoom VLC
        with patch.object(server_vlc_desktop.sys, "platform", "darwin"), patch(
            "server.vlc_desktop.subprocess.run", return_value=unittest.mock.MagicMock(returncode=0)
        ) as mock_mac_run:
            self.assertTrue(server_vlc.bring_vlc_window_to_front())
        self.assertEqual(mock_mac_run.call_args.args[0][0], "osascript")
        self.assertIn("AXZoomed", mock_mac_run.call_args.args[0][2])

        # Linux wmctrl raises and maximizes VLC
        with patch.object(server_vlc_desktop.sys, "platform", "linux"), patch(
            "server.vlc_desktop.os.name", "posix"
        ), patch(
            "server.vlc_desktop.subprocess.run",
            return_value=unittest.mock.MagicMock(returncode=0),
        ) as mock_wmctrl_run:
            self.assertTrue(server_vlc.bring_vlc_window_to_front())
        self.assertEqual(mock_wmctrl_run.call_args_list[0].args[0], ["wmctrl", "-a", "VLC"])
        self.assertEqual(
            mock_wmctrl_run.call_args_list[1].args[0],
            ["wmctrl", "-r", "VLC", "-b", "add,maximized_vert,maximized_horz"],
        )

        # Linux falls back from wmctrl to xdotool (with 100% 100% size) when wmctrl is unavailable
        with patch.object(server_vlc_desktop.sys, "platform", "linux"), patch(
            "server.vlc_desktop.os.name", "posix"
        ), patch(
            "server.vlc_desktop.subprocess.run",
            side_effect=[FileNotFoundError("no wmctrl"), unittest.mock.MagicMock(returncode=0)],
        ) as mock_lin_run:
            self.assertTrue(server_vlc.bring_vlc_window_to_front())
        self.assertEqual(mock_lin_run.call_args_list[1].args[0][0], "xdotool")
        self.assertIn("windowsize", mock_lin_run.call_args_list[1].args[0])

    def test_vlc_playlist_delete_and_empty(self):
        cdata = config_store.load_clients()
        cdata["devices"]["mob-pl"] = {
            "device_id": "mob-pl",
            "name": "PhonePl",
            "role": "admin",
            "token": "mob_tok_pl",
            "paired_at": 1.0,
        }
        config_store.save_clients(cdata)
        mob_headers = {
            "Authorization": "Bearer mob_tok_pl",
            "X-LazyAssistant-Device-Id": "mob-pl",
            "X-LazyAssistant-Device-Name": "PhonePl",
        }

        def fake_vlc_http(endpoint, params=None, vlc_port=None, vlc_pass=None, **kwargs):
            return (
                {"state": "playing", "aspectratio": "16:9", "information": {"category": {"meta": {"title": "Film"}}}},
                200,
            )

        with patch("server.vlc_state._fetch_vlc_http", side_effect=fake_vlc_http) as mock_vlc_http, patch(
            "server.vlc._fetch_vlc_http", side_effect=fake_vlc_http
        ) as mock_route_http, patch.object(server_vlc.vlc_event_broker, "notify_command"):
            aspect_resp = self.client.get(
                "/vlc/command?command=aspectratio&val=16:9",
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(aspect_resp.status_code, 200)
            self.assertEqual(aspect_resp.get_json()["aspect_ratio"], "16:9")
            self.assertEqual(mock_vlc_http.call_args.kwargs["params"], {"command": "aspectratio", "val": "16:9"})

            del_resp = self.client.get(
                "/vlc/command?command=pl_delete&id=7",
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(del_resp.status_code, 200)
            self.assertEqual(mock_route_http.call_args.kwargs["params"], {"command": "pl_delete", "id": "7"})

            mock_route_http.side_effect = None
            mock_route_http.return_value = ({"state": "stopped"}, 200)
            empty_resp = self.client.get(
                "/vlc/command?command=pl_empty",
                headers=mob_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
        self.assertEqual(empty_resp.status_code, 200)
        self.assertEqual(mock_route_http.call_args.kwargs["params"], {"command": "pl_empty"})
        payload = empty_resp.get_json()
        self.assertEqual(payload["aspect_ratio"], "default")
        self.assertEqual(payload["crop_ratio"], "Default")
        self.assertEqual(payload["audio_delay_ms"], 0)
        self.assertEqual(payload["subtitle_delay_ms"], 0)

    def test_security_vlc_ssrf_overrides_ignored_and_cli_password_omitted(self):
        runtime_state.set_vlc_config(8080, "real_vlc_secret")
        captured_calls = []

        def fake_fetch(subpath, params=None, vlc_port=8080, vlc_pass="", conn=None):
            captured_calls.append((subpath, vlc_port, vlc_pass))
            return {"state": "paused"}, 200

        with patch("server.vlc._fetch_vlc_http", side_effect=fake_fetch):
            res = self.client.get(
                "/vlc/status?vlc_port=5000&vlc_password=attacker_pw",
                headers={
                    "Authorization": f"Bearer {runtime_state.auth_token}",
                    "X-VLC-Port": "6379",
                    "X-VLC-Password": "ssrf_pw",
                },
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
        self.assertEqual(res.status_code, 200)
        self.assertEqual(captured_calls, [("status.json", 8080, "real_vlc_secret")])

        # launch_vlc must configure vlcrc instead of passing --http-password= on CLI args
        vlcrc_path = os.path.join(self._tmpdir.name, "vlcrc")
        with patch("server.vlc_desktop.get_vlcrc_path", return_value=vlcrc_path), patch(
            "server.vlc_desktop._find_vlc_executable", return_value=["/usr/bin/vlc"]
        ), patch(
            "server.vlc_desktop.subprocess.Popen", return_value=types.SimpleNamespace(pid=999)
        ) as mock_popen, patch(
            "server.vlc_desktop.check_vlc_http_running", return_value=True
        ), patch(
            "server.vlc_desktop.bring_vlc_window_to_front", return_value=True
        ), patch.object(server_vlc.vlc_event_broker, "notify_command"):
            launch_res = server_vlc.launch_vlc(vlc_port=8080, vlc_pass="super_secret_vlc")
        self.assertTrue(launch_res["launched"])
        popen_args = mock_popen.call_args.args[0]
        self.assertFalse(any("--http-password" in str(a) for a in popen_args))
        with open(vlcrc_path, "r", encoding="utf-8") as vf:
            self.assertIn("http-password=super_secret_vlc", vf.read())

    def test_security_vlc_command_allowlist_and_fail_closed_auth(self):
        captured_calls = []

        def fake_fetch(subpath, params=None, vlc_port=8080, vlc_pass="", conn=None):
            captured_calls.append((subpath, params))
            return {"state": "playing"}, 200

        with patch("server.vlc._fetch_vlc_http", side_effect=fake_fetch):
            # 1. /vlc/status strips query params so VLC cannot execute commands via /vlc/status?command=...
            r_status = self.client.get(
                "/vlc/status?command=in_play&input=file:///etc/passwd",
                headers={"Authorization": f"Bearer {runtime_state.auth_token}"},
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(r_status.status_code, 200)
            self.assertEqual(captured_calls[-1], ("status.json", None))

            # 2. /vlc/command blocks media injection commands and disallowed hotkeys
            for bad_url in (
                "/vlc/command?command=in_play&input=file:///C:/secret.mp4",
                "/vlc/command?command=in_enqueue&input=http://127.0.0.1:8080/internal",
                "/vlc/command?command=addsubtitle&val=/etc/passwd",
                "/vlc/command?command=pl_play&id=5&input=file:///C:/secret.mp4",
                "/vlc/command?command=key&val=quit",
            ):
                r_bad = self.client.get(
                    bad_url,
                    headers={"Authorization": f"Bearer {runtime_state.auth_token}"},
                    environ_base={"REMOTE_ADDR": "192.168.1.40"},
                )
                self.assertEqual(r_bad.status_code, 400, f"Expected 400 for {bad_url}")

            # 3. Valid allowlisted playback command succeeds with stripped unexpected params
            r_good = self.client.get(
                "/vlc/command?command=pl_pause&extra=ignored",
                headers={"Authorization": f"Bearer {runtime_state.auth_token}"},
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(r_good.status_code, 200)
            self.assertEqual(captured_calls[-1], ("status.json", {"command": "pl_pause"}))

        # 4. Unauthenticated /status and /events always fail closed with 401 even if auth_token were empty
        orig_token = runtime_state.auth_token
        try:
            runtime_state.set_auth_token("")
            r_unauth = self.raw_client.get(
                "/status",
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(r_unauth.status_code, 401)
        finally:
            runtime_state.set_auth_token(orig_token)

    def test_guest_vlc_only_policy_toggle_and_enforcement(self):
        cdata = config_store.load_clients()
        cdata["devices"]["pol-admin-1"] = {
            "device_id": "pol-admin-1",
            "name": "AdminPhone",
            "role": "admin",
            "token": "tok_pol_admin",
            "paired_at": 100.0,
        }
        cdata["devices"]["pol-guest-1"] = {
            "device_id": "pol-guest-1",
            "name": "GuestPhone",
            "role": "guest",
            "token": "tok_pol_guest",
            "paired_at": 100.0,
        }
        config_store.save_clients(cdata)

        csrf_headers = {"X-CSRF-Token": runtime_state.dashboard_csrf_token}
        guest_headers = {"Authorization": "Bearer tok_pol_guest", "X-LazyAssistant-Device-Id": "pol-guest-1"}
        admin_headers = {"Authorization": "Bearer tok_pol_admin", "X-LazyAssistant-Device-Id": "pol-admin-1"}

        # Enable guest_vlc_only
        r_pol = self.client.post(
            "/api/web/security/guest-policy",
            json={"guest_vlc_only": True},
            headers=csrf_headers,
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        self.assertEqual(r_pol.status_code, 200)
        self.assertTrue(r_pol.get_json()["guest_vlc_only"])

        # Visible in web state & mobile /status
        self.assertTrue(self.client.get("/api/web/state", environ_base={"REMOTE_ADDR": "127.0.0.1"}).get_json()["guest_vlc_only"])
        mob_status = self.client.get("/status", headers=guest_headers, environ_base={"REMOTE_ADDR": "192.168.1.60"}).get_json()
        self.assertTrue(mob_status["guest_vlc_only"])

        # Guest blocked from host audio, display brightness, and system media keys
        with patch("server.routes_mobile.set_system_volume", return_value=50), patch(
            "server.routes_mobile.set_system_mute", return_value=True
        ), patch("server.routes_mobile.set_system_brightness"), patch("server.routes_mobile.send_system_media_key"):
            self.assertEqual(
                self.client.post("/audio/volume", json={"volume": 50}, headers=guest_headers, environ_base={"REMOTE_ADDR": "192.168.1.60"}).status_code,
                403,
            )
            self.assertEqual(
                self.client.post("/audio/mute", json={}, headers=guest_headers, environ_base={"REMOTE_ADDR": "192.168.1.60"}).status_code,
                403,
            )
            self.assertEqual(
                self.client.post("/display/brightness", json={"brightness": 60}, headers=guest_headers, environ_base={"REMOTE_ADDR": "192.168.1.60"}).status_code,
                403,
            )
            self.assertEqual(
                self.client.post("/media/play_pause", headers=guest_headers, environ_base={"REMOTE_ADDR": "192.168.1.60"}).status_code,
                403,
            )
            # Admin still allowed
            self.assertEqual(
                self.client.post("/audio/mute", json={}, headers=admin_headers, environ_base={"REMOTE_ADDR": "192.168.1.61"}).status_code,
                200,
            )

        # Guest still retains VLC status/playback access
        with patch("server.vlc._fetch_vlc_http", return_value=({"state": "playing"}, 200)):
            self.assertEqual(
                self.client.get("/vlc/status", headers=guest_headers, environ_base={"REMOTE_ADDR": "192.168.1.60"}).status_code,
                200,
            )

        # Disable policy -> guest regains host mute access
        self.client.post(
            "/api/web/security/guest-policy",
            json={"guest_vlc_only": False},
            headers=csrf_headers,
            environ_base={"REMOTE_ADDR": "127.0.0.1"},
        )
        with patch("server.routes_mobile.set_system_mute", return_value=True):
            self.assertEqual(
                self.client.post("/audio/mute", json={"muted": True}, headers=guest_headers, environ_base={"REMOTE_ADDR": "192.168.1.60"}).status_code,
                200,
            )

    def test_power_timer_and_vlc_end_action_mutual_exclusion(self):
        from server.power_controls import get_scheduled_power_state

        headers = {"Authorization": f"Bearer {runtime_state.auth_token}"}
        playing_snap = ({"state": "playing", "length": 120, "time": 10}, 200)
        with patch("server.vlc._fetch_vlc_http", return_value=playing_snap), patch.object(
            server_vlc.vlc_event_broker, "ensure_watching"
        ):
            r_arm = self.client.post(
                "/vlc/end-action",
                json={"action": "sleep", "mode": "after_track", "grace_seconds": 30},
                headers=headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(r_arm.status_code, 200)
            self.assertTrue(server_vlc.get_vlc_end_action_state()["armed"])

        # Scheduling /power/shutdown cancels any armed VLC end-action
        with patch("server.power_controls._sc_run_cmd"):
            r_pwr = self.client.post(
                "/power/shutdown",
                json={"delay": 120},
                headers=headers,
                environ_base={"REMOTE_ADDR": "192.168.1.40"},
            )
            self.assertEqual(r_pwr.status_code, 200)
            self.assertIsNotNone(get_scheduled_power_state())
            self.assertFalse(server_vlc.get_vlc_end_action_state()["armed"])

            # Arming VLC end-action cancels active scheduled power timer
            with patch("server.vlc._fetch_vlc_http", return_value=playing_snap), patch.object(
                server_vlc.vlc_event_broker, "ensure_watching"
            ):
                r_arm2 = self.client.post(
                    "/vlc/end-action",
                    json={"action": "shutdown", "mode": "after_playlist", "grace_seconds": 25},
                    headers=headers,
                    environ_base={"REMOTE_ADDR": "192.168.1.40"},
                )
                self.assertEqual(r_arm2.status_code, 200)
            self.assertTrue(server_vlc.get_vlc_end_action_state()["armed"])
            self.assertIsNone(get_scheduled_power_state())
        server_vlc.cancel_vlc_end_action(source_device_id="test_cleanup", quiet_if_idle=True)

    def test_vlc_focus_http_and_close_extra_windows(self):
        csrf_headers = {"X-CSRF-Token": runtime_state.dashboard_csrf_token}
        # 1. Safety guard: refuse to kill VLC windows when http_owner_pid cannot be confirmed
        with patch(
            "server.vlc_desktop.get_vlc_instance_info",
            return_value={
                "vlc_instance_count": 2,
                "vlc_port": 8080,
                "vlc_http_reachable": True,
                "http_owner_pid": None,
                "vlc_instance_warning": "2 VLC windows",
            },
        ):
            r_unsafe = self.client.post(
                "/api/web/vlc/close-extra",
                headers=csrf_headers,
                environ_base={"REMOTE_ADDR": "127.0.0.1"},
            )
            self.assertEqual(r_unsafe.status_code, 409)

        # 2. With http_owner_pid confirmed, only non-owner PID is terminated
        terminated = []
        fake_procs = [
            types.SimpleNamespace(pid=101, terminate=lambda: terminated.append(101)),
            types.SimpleNamespace(pid=202, terminate=lambda: terminated.append(202)),
        ]
        info_sequence = [
            {
                "vlc_instance_count": 2,
                "vlc_port": 8080,
                "vlc_http_reachable": True,
                "http_owner_pid": 101,
                "vlc_instance_warning": "2 VLC windows",
            },
            {
                "vlc_instance_count": 1,
                "vlc_port": 8080,
                "vlc_http_reachable": True,
                "http_owner_pid": 101,
                "vlc_instance_warning": "",
            },
        ]
        with patch("server.vlc_desktop.get_vlc_instance_info", side_effect=info_sequence), patch(
            "server.vlc_desktop._iter_vlc_processes", return_value=fake_procs
        ):
            r_close = self.client.post(
                "/api/web/vlc/close-extra",
                headers=csrf_headers,
                environ_base={"REMOTE_ADDR": "127.0.0.1"},
            )
            self.assertEqual(r_close.status_code, 200)
            data = r_close.get_json()
            self.assertEqual(data["closed_pids"], [202])
            self.assertEqual(data["kept_pid"], 101)
            self.assertEqual(terminated, [202])

        # 3. Focus HTTP VLC targets owner PID; returns 404 when no VLC is running
        with patch(
            "server.vlc_desktop.get_vlc_instance_info",
            return_value={
                "vlc_instance_count": 1,
                "vlc_port": 8080,
                "vlc_http_reachable": True,
                "http_owner_pid": 101,
                "vlc_instance_warning": "",
            },
        ), patch("server.vlc_desktop.bring_vlc_window_to_front", return_value=True) as mock_front:
            r_focus = self.client.post(
                "/api/web/vlc/focus-http",
                headers=csrf_headers,
                environ_base={"REMOTE_ADDR": "127.0.0.1"},
            )
            self.assertEqual(r_focus.status_code, 200)
            self.assertTrue(r_focus.get_json()["focused"])
            mock_front.assert_called_once_with(preferred_pid=101, wait_timeout=1.0)

        with patch(
            "server.vlc_desktop.get_vlc_instance_info",
            return_value={
                "vlc_instance_count": 0,
                "vlc_port": 8080,
                "vlc_http_reachable": False,
                "http_owner_pid": None,
                "vlc_instance_warning": "",
            },
        ), patch("server.vlc_desktop.bring_vlc_window_to_front", return_value=False):
            r_none = self.client.post(
                "/api/web/vlc/focus-http",
                headers=csrf_headers,
                environ_base={"REMOTE_ADDR": "127.0.0.1"},
            )
            self.assertEqual(r_none.status_code, 404)

    def test_brightness_cache_invalidation_and_tls_fp_cache(self):
        from server import system_controls, tls_cert

        system_controls.invalidate_brightness_cache()
        fake_sbc = types.SimpleNamespace(
            get_brightness=MagicMock(return_value=[{"name": "Monitor 1", "brightness": 72}])
        )
        with patch.dict(sys.modules, {"screen_brightness_control": fake_sbc}):
            first = system_controls.get_monitors_brightness()
            second = system_controls.get_monitors_brightness()
            self.assertTrue(first["supported"])
            self.assertEqual(first["brightness"], 72)
            self.assertEqual(second["brightness"], 72)
            self.assertEqual(fake_sbc.get_brightness.call_count, 1)

            system_controls.invalidate_brightness_cache()
            third = system_controls.get_monitors_brightness()
            self.assertEqual(third["brightness"], 72)
            self.assertEqual(fake_sbc.get_brightness.call_count, 2)

        with tempfile.NamedTemporaryFile("wb", delete=False) as cf:
            cert_path = cf.name
            cf.write(b"first-cert-bytes")
        try:
            fake_ssl = types.SimpleNamespace(PEM_cert_to_DER_cert=lambda pem: pem.encode("utf-8"))
            with patch.dict(sys.modules, {"ssl": fake_ssl}):
                # Write PEM-like header/footer so extractor returns consistent payload
                with open(cert_path, "wb") as fh:
                    fh.write(b"-----BEGIN CERTIFICATE-----\nQUJDRA==\n-----END CERTIFICATE-----\n")
                fp1 = tls_cert.get_cert_sha256_fingerprint(cert_path)
                fp2 = tls_cert.get_cert_sha256_fingerprint(cert_path)
                self.assertTrue(fp1)
                self.assertEqual(fp1, fp2)

                with open(cert_path, "wb") as fh:
                    fh.write(b"-----BEGIN CERTIFICATE-----\nRVhUUlpa\n-----END CERTIFICATE-----\n")
                fp3 = tls_cert.get_cert_sha256_fingerprint(cert_path)
                self.assertTrue(fp3)
                self.assertNotEqual(fp1, fp3)
        finally:
            os.unlink(cert_path)

    def test_vlc_fetch_resolver_respects_all_module_patches(self):
        from server.routes_mobile_vlc import _fetch_active_vlc_http

        for target in (
            "server.vlc._fetch_vlc_http",
            "server.vlc_state._fetch_vlc_http",
        ):
            with patch(target, return_value=({"patched_target": target}, 200)):
                data, code = _fetch_active_vlc_http("status.json", vlc_port=19999)
                self.assertEqual(code, 200)
                self.assertEqual(data["patched_target"], target)

    def test_status_advertises_supports_repeat_mode(self):
        auth_headers = {
            "Authorization": "Bearer test_master_token_123456",
            "X-LazyAssistant-Device-Id": "cap-dev",
            "X-LazyAssistant-Device-Name": "Pixel",
        }
        resp = self.client.get(
            "/status",
            headers=auth_headers,
            environ_base={"REMOTE_ADDR": "192.168.1.30"},
        )
        self.assertEqual(resp.status_code, 200)
        body = resp.get_json()
        self.assertTrue(body.get("supports_repeat_mode"))

    def test_vlc_repeat_mode_atomic_toggles_and_validation(self):
        auth_headers = {
            "Authorization": "Bearer test_master_token_123456",
            "X-LazyAssistant-Device-Id": "repeat-dev",
            "X-LazyAssistant-Device-Name": "Pixel",
        }
        state = {"loop": True, "repeat": False}
        seen_commands = []

        def fake_with_pool(_port, _pass, fn):
            def send_req(params=None):
                if params:
                    cmd = params.get("command")
                    seen_commands.append(cmd)
                    if cmd == "pl_loop":
                        state["loop"] = not state["loop"]
                    elif cmd == "pl_repeat":
                        state["repeat"] = not state["repeat"]
                return {"state": "playing", "loop": state["loop"], "repeat": state["repeat"]}, 200

            return fn(send_req)

        with patch("server.vlc_state._with_pooled_vlc_conn", side_effect=fake_with_pool), patch(
            "server.routes_mobile_vlc.vlc_event_broker.notify_command"
        ) as mock_notify:
            # queue -> one toggles both pl_loop (off) and pl_repeat (on) in one request
            resp = self.client.get(
                "/vlc/command?command=repeat_mode&val=one",
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(resp.status_code, 200)
            payload = resp.get_json()
            self.assertFalse(payload["loop"])
            self.assertTrue(payload["repeat"])
            self.assertEqual(seen_commands, ["pl_loop", "pl_repeat"])
            self.assertEqual(mock_notify.call_count, 1)

            # Idempotent one -> one issues zero VLC toggles
            seen_commands.clear()
            resp_same = self.client.get(
                "/vlc/command?command=repeat_mode&val=one",
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(resp_same.status_code, 200)
            self.assertEqual(seen_commands, [])

            # Invalid value returns HTTP 400
            resp_bad = self.client.get(
                "/vlc/command?command=repeat_mode&val=invalid",
                headers=auth_headers,
                environ_base={"REMOTE_ADDR": "192.168.1.30"},
            )
            self.assertEqual(resp_bad.status_code, 400)

    def test_vlc_end_action_countdown_wakes_immediately_on_cancel(self):
        from server import vlc_end_action

        cancel_ev = threading.Event()
        with vlc_end_action._vlc_end_action_lock:
            vlc_end_action._vlc_end_countdown_gen += 1
            gen = vlc_end_action._vlc_end_countdown_gen
            vlc_end_action._vlc_end_action_state.update(
                {
                    "armed": True,
                    "action": "sleep",
                    "mode": "after_playlist",
                    "grace_seconds": 10,
                    "countdown_remaining": 10,
                    "vlc_port": 8080,
                    "vlc_pass": "vlcpass",
                    "countdown_event": cancel_ev,
                }
            )

        with (
            patch("server.tray.notify_tray"),
            patch("server.vlc_end_action._emit_vlc_end_action_update"),
            patch("server.vlc_end_action._execute_vlc_end_power_action") as mock_exec,
        ):
            t0 = time.monotonic()
            countdown_thread = threading.Thread(
                target=vlc_end_action._run_end_action_countdown,
                args=(gen, "sleep", "after_playlist", 10, 8080, "vlcpass"),
                kwargs={"cancel_event": cancel_ev},
                daemon=True,
            )
            countdown_thread.start()
            time.sleep(0.05)
            vlc_end_action.cancel_vlc_end_action(source_device_id="unit-test")
            countdown_thread.join(timeout=0.5)
            elapsed = time.monotonic() - t0

        self.assertFalse(countdown_thread.is_alive())
        self.assertLess(elapsed, 0.5)
        mock_exec.assert_not_called()

    def test_api_web_state_uses_cached_vlc_http_status_without_reprobing(self):
        with (
            patch("server.vlc_broker.VlcEventBroker.get_cached_http_status", return_value=True),
            patch("server.vlc.check_vlc_http_running") as mock_probe,
        ):
            resp = self.client.get("/api/web/state", environ_base={"REMOTE_ADDR": "127.0.0.1"})

        self.assertEqual(resp.status_code, 200)
        payload = json.loads(
            resp.get_data(as_text=True) if hasattr(resp, "get_data") else resp._data.decode("utf-8")
        )
        self.assertTrue(payload.get("vlc", {}).get("running"))
        mock_probe.assert_not_called()

    def test_vlc_subtitle_scale_coalesces_concurrent_requests(self):
        from server import vlc_state

        sent_keys = []
        normal_entered = threading.Event()
        allow_continue = threading.Event()

        def fake_with_vlc_conn(vlc_port, vlc_pass, fn, pooled=True):
            def send_req(params=None):
                val = (params or {}).get("val")
                sent_keys.append(val)
                if val == "subtitle-text-scale-normal":
                    normal_entered.set()
                    allow_continue.wait(timeout=1.5)
                return {"sub_text_scale": 100}, 200

            return fn(send_req)

        with vlc_state._SUB_SCALE_COALESCE_LOCK:
            vlc_state._SUB_SCALE_ACTIVE.clear()

        owner_result = {}

        def run_owner():
            owner_result["res"] = vlc_state._execute_vlc_subtitle_scale(120, 8080, "vlcpass")

        with patch("server.vlc_state._with_vlc_conn", side_effect=fake_with_vlc_conn):
            owner_thread = threading.Thread(target=run_owner, daemon=True)
            owner_thread.start()
            self.assertTrue(normal_entered.wait(timeout=1.0))

            coalesced_data, coalesced_code = vlc_state._execute_vlc_subtitle_scale(140, 8080, "vlcpass")
            allow_continue.set()
            owner_thread.join(timeout=2.0)

        self.assertEqual(coalesced_code, 200)
        self.assertEqual(coalesced_data.get("sub_text_scale"), 140)
        self.assertIn("res", owner_result)
        final_data, final_code = owner_result["res"]
        self.assertEqual(final_code, 200)
        self.assertEqual(final_data.get("sub_text_scale"), 140)
        self.assertEqual(sent_keys.count("subtitle-text-scale-normal"), 1)
        self.assertEqual(sent_keys.count("subtitle-text-scale-up"), 4)


if __name__ == "__main__":
    unittest.main()
