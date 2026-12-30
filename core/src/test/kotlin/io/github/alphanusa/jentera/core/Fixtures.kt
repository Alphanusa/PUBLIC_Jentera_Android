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
    {"id":"$id","name":"$name","host":"10.0.0.2","port":22,"username":"jentera","environment":"staging","tags":[],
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

fun ok(data: String) = MockResponse(body = """{"message":"ok","data":$data}""")

fun refused(status: Int, body: String) = MockResponse(code = status, body = body)

fun MockWebServer.api(http: OkHttpClient = httpClient(), token: String? = "rahasia") = Api(url("/"), http, token)
