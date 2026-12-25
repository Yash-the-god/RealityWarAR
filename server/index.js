const http = require("http");
const { WebSocketServer } = require("ws");
const crypto = require("crypto");

const PORT = process.env.PORT || 8765;
const MAX_HP = 500;

const WEAPONS = {
  aether_x9: { name: "AETHER-X9 PULSE", dmg: 42, pellets: 1, spread: 0.008, range: 40, minMs: 100 },
  nova_scatter: { name: "NOVA-SCATTER MK4", dmg: 34, pellets: 5, spread: 0.085, range: 16, minMs: 420 },
  hyperion_v7: { name: "HYPERION-V7 VOLT", dmg: 23, pellets: 1, spread: 0.022, range: 26, minMs: 55 },
  chronos_rail: { name: "CHRONOS RAIL-01", dmg: 165, pellets: 1, spread: 0.001, range: 75, minMs: 700 }
};

const rooms = new Map();

function getOrCreateRoom(code, mode) {
  if (!rooms.has(code)) {
    rooms.set(code, {
      code,
      mode: mode || "SQUAD_TEAM_3V3",
      hostId: "",
      started: false,
      ended: false,
      blueScore: 0,
      redScore: 0,
      timeRemaining: 180,
      players: new Map(),
      savedStats: new Map()
    });
  }
  return rooms.get(code);
}

function raySphereHit(ox, oy, oz, dx, dy, dz, cx, cy, cz, r, maxDist) {
  const ocx = ox - cx, ocy = oy - cy, ocz = oz - cz;
  const b = ocx * dx + ocy * dy + ocz * dz;
  const c = (ocx * ocx + ocy * ocy + ocz * ocz) - r * r;
  const disc = b * b - c;
  if (disc < 0) return null;
  const sq = Math.sqrt(disc);
  const t1 = -b - sq;
  if (t1 >= 0.12 && t1 <= maxDist) return t1;
  const t2 = -b + sq;
  if (t1 < 0.12 && t2 > 0.12) return 0.18;
  return null;
}

function getRewoundPos(target, rewindMs, now) {
  if (rewindMs <= 8 || target.history.length < 2) return target.pos;
  const tTarget = now - rewindMs;
  let before = null, after = null;
  for (const s of target.history) {
    if (s.t <= tTarget) before = s;
    else { after = s; break; }
  }
  let res = target.pos;
  if (before && after && after.t > before.t) {
    const a = Math.max(0, Math.min(1, (tTarget - before.t) / (after.t - before.t)));
    res = {
      x: before.x + (after.x - before.x) * a,
      y: before.y + (after.y - before.y) * a,
      z: before.z + (after.z - before.z) * a
    };
  } else if (before) {
    res = { x: before.x, y: before.y, z: before.z };
  }
  const dist = Math.hypot(res.x - target.pos.x, res.y - target.pos.y, res.z - target.pos.z);
  return dist <= 2.2 ? res : target.pos;
}

const server = http.createServer((req, res) => {
  res.writeHead(200, { "Content-Type": "text/plain" });
  res.end("Reality War AR v6.0 Authoritative Lag-Compensated WebSocket Server Online\n");
});

const wss = new WebSocketServer({ server });

function broadcast(room, payload) {
  const txt = JSON.stringify(payload);
  for (const p of room.players.values()) {
    if (p.ws.readyState === 1) p.ws.send(txt);
  }
}

function broadcastState(room) {
  const players = [];
  for (const p of room.players.values()) {
    players.push({
      id: p.id, name: p.name, team: p.team, slot: p.slot,
      weaponId: p.weaponId, hp: p.hp, maxHp: MAX_HP,
      kills: p.kills, deaths: p.deaths, score: p.score,
      respawn: p.respawnSec, prot: p.spawnProtectSec, cal: p.cal,
      px: p.pos.x, py: p.pos.y, pz: p.pos.z,
      vx: p.vel.x, vy: p.vel.y, vz: p.vel.z,
      fx: p.fwd.x, fy: p.fwd.y, fz: p.fwd.z
    });
  }
  broadcast(room, {
    type: "STATE",
    roomCode: room.code,
    mode: room.mode,
    started: room.started,
    ended: room.ended,
    hostId: room.hostId,
    blueScore: room.blueScore,
    redScore: room.redScore,
    timeSec: Math.ceil(room.timeRemaining),
    players
  });
}

function startOrRematch(room) {
  room.started = true;
  room.ended = false;
  room.blueScore = 0;
  room.redScore = 0;
  room.timeRemaining = 180;
  room.savedStats.clear();
  for (const p of room.players.values()) {
    p.hp = MAX_HP; p.kills = 0; p.deaths = 0; p.score = 0; p.respawnSec = 0; p.spawnProtectSec = 1.5;
  }
  broadcast(room, { type: "MATCH_START", roomCode: room.code, mode: room.mode });
  broadcast(room, { type: "FEED", msg: "LIVE MATCH STARTED — 500 HP ARENA!" });
  broadcastState(room);
}

wss.on("connection", (ws) => {
  let currentRoom = null;
  let currentPlayer = null;

  ws.on("message", (raw) => {
    let msg;
    try { msg = JSON.parse(raw.toString()); } catch { return; }

    if (msg.type === "JOIN") {
      const code = (msg.roomCode || "1001").toString().toUpperCase().slice(0, 8);
      const room = getOrCreateRoom(code, msg.mode);
      if (room.players.size >= 6) {
        ws.send(JSON.stringify({ type: "ERROR", msg: "Room full (6/6)" }));
        ws.close();
        return;
      }
      const id = crypto.randomBytes(4).toString("hex");
      const name = (msg.name || "AGENT").toString().slice(0, 14).toUpperCase();
      const restored = room.savedStats.get(name);
      if (restored) room.savedStats.delete(name);

      const usedSlots = new Set([...room.players.values()].map(p => p.slot));
      let slot = 0;
      while (usedSlots.has(slot) && slot < 6) slot++;

      let team = restored ? restored.team : "NONE";
      if (!restored && room.mode === "SQUAD_TEAM_3V3") {
        const blues = [...room.players.values()].filter(p => p.team === "BLUE").length;
        const reds = [...room.players.values()].filter(p => p.team === "RED").length;
        team = (msg.team === "RED" && reds < 3) ? "RED" : (blues < 3 ? "BLUE" : "RED");
      }

      const player = {
        id, ws, slot, team, name,
        weaponId: msg.weaponId || "aether_x9",
        hp: MAX_HP,
        kills: restored ? restored.kills : 0,
        deaths: restored ? restored.deaths : 0,
        score: restored ? restored.score : 0,
        respawnSec: 0, spawnProtectSec: 1.5, cal: false,
        pos: { x: 0, y: 0, z: 0 }, vel: { x: 0, y: 0, z: 0 }, fwd: { x: 0, y: 0, z: -1 },
        lastPoseMs: Date.now(), lastFireMs: 0, history: []
      };
      room.players.set(id, player);
      if (!room.hostId || !room.players.has(room.hostId)) room.hostId = id;
      currentRoom = room;
      currentPlayer = player;

      ws.send(JSON.stringify({
        type: "WELCOME", playerId: id, slotIndex: slot, team,
        roomCode: room.code, mode: room.mode, isHost: id === room.hostId, started: room.started
      }));
      broadcastState(room);
    } else if (!currentRoom || !currentPlayer) {
      return;
    } else if (msg.type === "PING") {
      ws.send(JSON.stringify({ type: "PONG", t: msg.t || 0 }));
    } else if ((msg.type === "START_MATCH" || msg.type === "REMATCH") && currentPlayer.id === currentRoom.hostId) {
      startOrRematch(currentRoom);
    } else if (msg.type === "POSE") {
      const now = Date.now();
      const nx = +msg.px || 0, ny = +msg.py || 0, nz = +msg.pz || 0;
      const dt = Math.max(0.015, Math.min(0.5, (now - currentPlayer.lastPoseMs) / 1000));
      let vx = (nx - currentPlayer.pos.x) / dt;
      let vy = (ny - currentPlayer.pos.y) / dt;
      let vz = (nz - currentPlayer.pos.z) / dt;
      const spd = Math.hypot(vx, vy, vz);
      if (spd > 8.5) { vx = vx / spd * 8.5; vy = vy / spd * 8.5; vz = vz / spd * 8.5; }
      currentPlayer.vel = { x: vx, y: vy, z: vz };
      currentPlayer.pos = { x: nx, y: ny, z: nz };
      currentPlayer.lastPoseMs = now;
      currentPlayer.fwd = { x: +msg.fx || 0, y: +msg.fy || 0, z: +msg.fz || -1 };
      if (msg.weaponId) currentPlayer.weaponId = msg.weaponId;
      currentPlayer.history.push({ t: now, x: nx, y: ny, z: nz });
      while (currentPlayer.history.length > 24 || (currentPlayer.history.length && now - currentPlayer.history[0].t > 650)) {
        currentPlayer.history.shift();
      }
    } else if (msg.type === "CALIBRATED") {
      currentPlayer.cal = !!msg.value;
    } else if (msg.type === "TEAM_SWITCH" && currentRoom.mode === "SQUAD_TEAM_3V3") {
      if (msg.team === "BLUE" || msg.team === "RED") {
        const count = [...currentRoom.players.values()].filter(p => p.team === msg.team).length;
        if (count < 3) { currentPlayer.team = msg.team; broadcastState(currentRoom); }
      }
    } else if (msg.type === "FIRE" && currentRoom.started && !currentRoom.ended && currentPlayer.hp > 0) {
      const w = WEAPONS[msg.weaponId] || WEAPONS.aether_x9;
      const now = Date.now();
      if (now - currentPlayer.lastFireMs < w.minMs) return;
      currentPlayer.lastFireMs = now;
      const rewindMs = Math.max(0, Math.min(175, (+msg.pingMs || 20) / 2));

      const ox = +msg.ox || 0, oy = +msg.oy || 0, oz = +msg.oz || 0;
      let dx = +msg.dx || 0, dy = +msg.dy || 0, dz = +msg.dz || -1;
      const dlen = Math.hypot(dx, dy, dz) || 1;
      dx /= dlen; dy /= dlen; dz /= dlen;

      const ux = Math.abs(dy) > 0.94 ? 1 : 0, uy = Math.abs(dy) > 0.94 ? 0 : 1, uz = 0;
      let rx = dy * uz - dz * uy, ry = dz * ux - dx * uz, rz = dx * uy - dy * ux;
      const rlen = Math.hypot(rx, ry, rz) || 1; rx /= rlen; ry /= rlen; rz /= rlen;
      const vx = ry * dz - rz * dy, vy = rz * dx - rx * dz, vz = rx * dy - ry * dx;

      const dmgMap = new Map();
      const hsMap = new Map();
      const distMap = new Map();

      for (let p = 0; p < w.pellets; p++) {
        const sx = w.pellets > 1 ? (Math.random() * 2 - 1) * w.spread : 0;
        const sy = w.pellets > 1 ? (Math.random() * 2 - 1) * w.spread : 0;
        let pdx = dx + rx * sx + vx * sy, pdy = dy + ry * sx + vy * sy, pdz = dz + rz * sx + vz * sy;
        const plen = Math.hypot(pdx, pdy, pdz) || 1; pdx /= plen; pdy /= plen; pdz /= plen;

        let best = null, bestT = w.range, isHead = false;
        for (const t of currentRoom.players.values()) {
          if (t.id === currentPlayer.id || t.hp <= 0 || t.spawnProtectSec > 0) continue;
          if (currentRoom.mode === "SQUAD_TEAM_3V3" && t.team === currentPlayer.team) continue;
          const tp = getRewoundPos(t, rewindMs, now);
          const ht = raySphereHit(ox, oy, oz, pdx, pdy, pdz, tp.x, tp.y + 0.35, tp.z, 0.25, bestT);
          if (ht !== null) { bestT = ht; best = t; isHead = true; }
          const tt = raySphereHit(ox, oy, oz, pdx, pdy, pdz, tp.x, tp.y - 0.08, tp.z, 0.48, bestT);
          if (tt !== null) { bestT = tt; best = t; isHead = false; }
        }
        if (best) {
          const falloff = w.pellets > 1 ? Math.max(0.45, 1 - (bestT / w.range) * 0.4) : 1;
          const pdmg = Math.max(1, Math.round(w.dmg * falloff * (isHead ? 1.5 : 1)));
          dmgMap.set(best, (dmgMap.get(best) || 0) + pdmg);
          if (isHead) hsMap.set(best, true);
          distMap.set(best, Math.min(distMap.get(best) || 999, bestT));
        }
      }

      let primary = null, primaryDmg = 0, primaryHs = false, primaryDist = w.range, anyKill = false;
      for (const [victim, dmg] of dmgMap.entries()) {
        const hs = !!hsMap.get(victim);
        const dist = distMap.get(victim) || 3;
        if (!primary || dmg > primaryDmg) { primary = victim; primaryDmg = dmg; primaryHs = hs; primaryDist = dist; }
        victim.hp = Math.max(0, victim.hp - dmg);
        if (victim.hp === 0) {
          anyKill = true; victim.deaths++; victim.respawnSec = 3.0;
          currentPlayer.kills++; currentPlayer.score += hs ? 250 : 200;
          if (currentRoom.mode === "SQUAD_TEAM_3V3") {
            if (currentPlayer.team === "BLUE") currentRoom.blueScore++; else currentRoom.redScore++;
          }
          broadcast(currentRoom, { type: "FEED", msg: `${currentPlayer.name} [${w.name}]${hs ? " [HEADSHOT]" : ""} ELIMINATED ${victim.name}` });
        } else {
          currentPlayer.score += hs ? 25 : 15;
        }
        if (victim.ws.readyState === 1) {
          victim.ws.send(JSON.stringify({ type: "DAMAGED", by: currentPlayer.name, dmg, hp: victim.hp, headshot: hs }));
        }
      }

      const endX = primary ? ox + dx * primaryDist : ox + dx * Math.min(w.range, 30);
      const endY = primary ? oy + dy * primaryDist : oy + dy * Math.min(w.range, 30);
      const endZ = primary ? oz + dz * primaryDist : oz + dz * Math.min(w.range, 30);

      broadcast(currentRoom, {
        type: "LASER_FX",
        shooterId: currentPlayer.id,
        weaponId: msg.weaponId || "aether_x9",
        sx: +msg.mx || ox, sy: +msg.my || oy, sz: +msg.mz || oz,
        ex: endX, ey: endY, ez: endZ,
        isHit: !!primary, isKill: anyKill, headshot: primaryHs, dmg: primaryDmg,
        victimId: primary ? primary.id : "", victimName: primary ? primary.name : ""
      });
    }
  });

  ws.on("close", () => {
    if (currentRoom && currentPlayer) {
      if (currentRoom.started && !currentRoom.ended) {
        currentRoom.savedStats.set(currentPlayer.name, {
          team: currentPlayer.team, kills: currentPlayer.kills, deaths: currentPlayer.deaths, score: currentPlayer.score
        });
      }
      currentRoom.players.delete(currentPlayer.id);
      if (currentRoom.players.size === 0) {
        rooms.delete(currentRoom.code);
      } else {
        if (currentRoom.hostId === currentPlayer.id) {
          currentRoom.hostId = currentRoom.players.keys().next().value || "";
        }
        broadcastState(currentRoom);
      }
    }
  });
});

setInterval(() => {
  for (const room of rooms.values()) {
    if (room.started && !room.ended) {
      room.timeRemaining = Math.max(0, room.timeRemaining - 0.033);
      for (const p of room.players.values()) {
        if (p.spawnProtectSec > 0) p.spawnProtectSec = Math.max(0, p.spawnProtectSec - 0.033);
        if (p.respawnSec > 0) {
          p.respawnSec = Math.max(0, p.respawnSec - 0.033);
          if (p.respawnSec === 0) { p.hp = MAX_HP; p.spawnProtectSec = 1.5; }
        }
      }
      if (room.timeRemaining === 0) {
        room.ended = true;
        broadcast(room, { type: "MATCH_END", summary: `MATCH OVER (BLUE ${room.blueScore} - ${room.redScore} RED)` });
      }
    }
    if (room.players.size > 0) broadcastState(room);
  }
}, 33);

server.listen(PORT, () => console.log(`Reality War AR v6.0 Server running on port ${PORT}`));
