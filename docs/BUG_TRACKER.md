# BUG TRACKER - v5.0 CYBER-OPS REMASTER

| ID | Issue Reported on Vivo V2338 | Root Cause | Resolution | Status |
| :--- | :--- | :--- | :--- | :--- |
| BUG-06 | Robots barely visible / invisible in AR | DEPTH16 top-3 confidence bits unmasked causing `alpha *= 0.14`, dark 0.28 base shading, small 0.27m radius | Fixed 13-bit DEPTH16 mask + X-ray 0.42 alpha, built 3D directional-lit bright metallic multi-part Cyber-Robots (2x size), added 2D screen-space targeting brackets + HP bars + off-screen arrows, set Depth Occlusion default OFF | FIXED |
| BUG-07 | UI looked flat / fake with raw audit text on Main Menu | Material flat buttons + Hardware Audit taking 45% of Main Menu | Created `CyberMatrixBackgroundView` (animated neon green/cyan digital rain + radar), chamfered `CyberPanelDrawable`, `EvoWeaponHoloPreviewView`, moved Hardware Audit into `SettingsActivity` | FIXED |
| BUG-08 | Multiplayer Lobby confusing + detected dummy IP `192.0.0.2` (`NET: DISCONNECTED`) | Cellular 464XLAT `192.0.0.2` matched IPv4 scan; users had to type raw IPs | Filtered out `192.0.0.x`/rmnet/clat IPs; created `RoomCodeCodec` encoding Host LAN IP into a 6-char shareable Room Code + Copy/WhatsApp Share + clean 2-tab Create/Join Lobby | FIXED |
