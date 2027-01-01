package io.github.alphanusa.jentera.core

import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient

fun sessionJson(id: String = "s1", server: String = "a", name: String = "Cek log") = """
    {"id":"$id","server":{"id":"$server","name":"web-1"},"name":"$name","purpose":"","working_directory":"/srv",
     "origin":"manual","status":"running","ended_reason":null,"persistent":true,"cols":80,"rows":24,
     "control":{"holder":{"id":"u1","name":"Sari"},"since":"2026-12-30T10:00:00Z"},"connection":null,"recording":true,
     "created_by":{"id":"u1","name":"Sari"},"created_at":"2026-12-30T10:00:00Z",
     "last_activity_at":"2026-12-30T10:00:00.123456Z","ended_at":null}
"""

fun serverJson(id: String = "a", name: String = "web-1") = """
    {"id":"$id","name":"$name","host":"10.0.0.2","port":22,"username":"jentera","tags":[],
     "description":"","platform":"linux","enabled":true,"status":"connected","status_reason":null,"sudo":"active",
     "agent_version":"1.0.0","latest_agent_version":"1.0.0","readiness":{"checked_at":"2026-12-30T10:00:00Z",
     "tools":[{"name":"tmux","path":"/usr/bin/tmux"},{"name":"codex","path":null}],"files":[]}}
"""

fun approvalJson(id: String = "p1", status: String = "pending") = """
    {"id":"$id","server":{"id":"a","name":"web-1"},"session":null,"session_check":"unknown","username":"jentera",
     "argv":["ls"],"exe":"/usr/bin/ls","command":"ls","has_hidden_characters":false,"reason":"","writable_args":[],
     "can_always_allow":true,"status":"$status","rule_id":null,"decided_by":null,"decided_at":null,"delivered_at":null,
     "created_at":"2026-12-30T10:00:00Z","expires_at":"2026-12-30T10:10:00Z"}
"""

fun taskJson(status: String = "running") = """
    {"id":"t1","list_id":"l1","title":"Test jadwal","instructions":"","criteria":"","check_command":null,"server":{"id":"a","name":"web-1"},
     "working_directory":"/srv","branch":null,"provider":"claude","account":{"id":"k1","name":"Kantor"},"account_reason":"","backup_account":null,
     "model":"sonnet","model_used":null,"model_reason":"","effort":null,"max_minutes":60,"depends_on":[],"status":"$status","waiting_for":null,
     "attempt":1,"session":null,"summary":"","links":[],"error":null,"check":null,
     "usage":{"input_tokens":null,"output_tokens":null,"cached_tokens":null,"total_tokens":412000,"cost_usd":null,"measured_at":"2026-12-30T10:00:00Z"},
     "position":0,"started_at":"2026-12-30T10:00:00Z","ended_at":null,"created_at":"2026-12-30T10:00:00Z"}
"""

fun taskListJson(task: String = taskJson()) = """
    {"id":"l1","title":"Booking API","status":"active","max_parallel":3,"connection":{"id":"c1","name":"Claude"},
     "chat":{"id":"h1","name":"Booking"},"project":null,"tasks":[$task],"usage":null,"created_at":"2026-12-30T10:00:00Z","ended_at":null}
"""

/** Events leave out what differs per user. */
fun accountJson(label: String = "Kantor", mine: String = "") = """
    {"id":"k1","provider":"claude","label":"$label","email":"","kind":"subscription","machine":null,"plan":null,"owner":null,$mine
     "max_sessions":1,"models":[],"default_model":null,"active":[],"queued":0,"chat_connections":[],"limits":null,"today":null,
     "servers":[{"server":{"id":"a","name":"web-1"},"status":"logged_in","email":null,"method":"browser","expires_at":null}],
     "created_at":"2026-12-30T10:00:00Z"}
"""

fun accessJson() = """
    {"id":"r1","connection":{"id":"c1","name":"Claude"},"chat":null,"kind":"folder","server":null,"folder":"/srv","session":null,
     "task_list":null,"reason":"","status":"pending","decided_by":null,"decided_at":null,"created_at":"2026-12-30T10:00:00Z"}
"""

/** With [more] also the files, which a list leaves out. */
fun skillJson(about: String = "Kode sederhana", proposal: String = "null", more: String = "") = """
    {"id":"k1","name":"ponytail","about":"$about","needs":"","worker":"chosen","leader":false,"enabled":true,"active":true,"scripts":false,
     "proposal":$proposal,$more"created_at":"2026-12-30T10:00:00Z","updated_at":"2026-12-30T10:00:00Z"}
"""

fun skillsJson(skill: String = skillJson()) = """{"skills":[$skill],"roles":{"leader":"Kamu leader.","worker":"Kamu worker."}}"""

fun ok(data: String) = MockResponse(body = """{"message":"ok","data":$data}""")

fun refused(status: Int, body: String) = MockResponse(code = status, body = body)

fun MockWebServer.api(http: OkHttpClient = httpClient(), token: String? = "rahasia") = Api(url("/"), http, token)
