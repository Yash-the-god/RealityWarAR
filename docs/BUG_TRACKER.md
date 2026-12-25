# BUG TRACKER — v8.0 LIGHT WARS TACTICAL REMASTER

| ID | Video / Photo Playtest Bug | Root Cause | v8.0 Fix | Status |
| :--- | :--- | :--- | :--- | :--- |
| BUG-13 | Fake human locks on blankets, clothes, and phone screens | Low 0.40 MediaPipe threshold + no anatomical validation | Raised confidence to 0.66 + strict head-above-shoulders anatomy check + 2-frame confirmation + real camera sensor orientation | FIXED |
| BUG-14 | Second phone stuck on "WAITING FOR HOST TO START" | Single MQTT START packet dropped; STATE(ACTIVE) did not trigger launch | Added triple-burst START + automatic client launch when STATE phase == ACTIVE | FIXED |
| BUG-15 | Duplicate `03. YASH-PRO` clone on re-join | Random UUID created every Join tap + non-editable default name | Added persistent per-device ID + editable Callsign box in Squad Lobby | FIXED |
| BUG-16 | Rematch kept Scoreboard open + old killfeed on screen | Rematch click & onMatchStarted did not clear `lastKillFeedMsg` or close modal reliably | Rematch & onMatchStarted now immediately clear killfeed & hide scoreboard | FIXED |
| BUG-17 | Boxy stub gun, black circle scope mask, cartoon beep SFX | Basic low-poly cubes, dark overlay path for ADS, pure sine sweep audio | Built Light Wars AR specular 3D tactical rifle + gloved hands + side 3D laser + open 3D holographic sight ADS + punchy layered gunfire/hitmarker audio | FIXED |
