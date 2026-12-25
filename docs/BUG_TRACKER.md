# BUG TRACKER — v7.0 LIVE VISION OVERHAUL

| ID | Real-Device Playtest Failure | Root Cause | v7.0 Resolution | Status |
| :--- | :--- | :--- | :--- | :--- |
| BUG-09 | Multiplayer required Hotspot / same Wi-Fi | Embedded LAN WebSocket server required private LAN IP | Replaced with pure-Kotlin MQTT-over-WSS 4G/5G Cloud Relay (`CloudMqttRelayClient`) + 5-digit Room Code | FIXED |
| BUG-10 | Friend appeared as frozen robot; live running/ducking not captured | Shared AR pose-only avatars could not track real human bodies | Integrated on-device MediaPipe 33-Joint `PoseLandmarker` (`LiveHumanVisionTracker`) tracking up to 5 real moving friends at 60Hz predicted overlay | FIXED |
| BUG-11 | Players kept respawning after dying | 3-second auto-respawn loop active | Implemented strict No-Respawn Elimination (500 HP, 1 Life -> Eliminated Spectator -> Last Survivor/Team Victory + 1-Tap Rematch) | FIXED |
| BUG-12 | Giant 3D blood cubes ("blood atoms") blocked vision; no crisp damage numbers | Oversized 3D octahedron particles spawned in camera view | Deleted 3D blood cubes; built `CombatVfxOverlayView` with crisp black-outlined PUBG/FF floating damage/headshot numbers & clean non-blocking blood impact spray | FIXED |
