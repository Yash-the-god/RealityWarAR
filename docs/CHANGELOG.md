# CHANGELOG - v6.0 (Build #5 Pro Flawless Edition)
- Added 3D crimson blood splatter particle engine (`BloodVfxSpawner`) + 2D screen blood impact droplets + floating damage & headshot popups (`-42`, `HEADSHOT -63`, `KILL!`).
- Replaced 1-point calibration with angle-independent 2-Point AR Calibration (`SET PT-A` -> `SET PT-B`) with dual emerald/gold 3D beacons & connecting axis line.
- Upgraded authoritative host & cloud servers (`MultiplayerHostServer.kt` + `server/index.js`) to 30Hz tick, 600ms lag-compensation rewind, headshot/torso hitboxes, point-blank hit fix, spawn protection, stat-restoring reconnect, and 1-tap `REMATCH`.
- Upgraded 3D Cyber-Trooper Avatars to rotate dynamically to friend's real camera yaw with animated running legs and a 3D laser rifle.
- Added live 6-player Scoreboard Overlay, 1-Tap Rematch button, Auto-Reconnect, Dual LAN/Cloud Lobby, Smart Hotspot Guard, and Android 16 `WifiManager.MulticastLock`.
