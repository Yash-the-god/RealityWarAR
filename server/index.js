const http = require("http");
const { WebSocketServer } = require("ws");
const crypto = require("crypto");

const PORT = process.env.PORT || 8765;
const MAX_HP = 500;

const WEAPONS = {
  aether_x9: { name: "AETHER-X9 PULSE", dmg: 42, pellets: 1, range: 40, minMs: 100 },
  nova_scatter: { name: "NOVA-SCATTER MK4", dmg: 34, pellets: 5, range: 16, minMs: 420 },
  hyperion_v7: { name: "HYPERION-V7 VOLT", dmg: 23, pellets: 1, range: 26, minMs: 55 },
  chronos_rail: { name: "CHRONOS RAIL-01", dmg: 165, pellets: 1, range: 75, minMs: 700 }
};

const rooms = new Map();

function getOrCreateRoom(code, mode) {
  if (!rooms.has(code)) {
    rooms.set(code, {
      code,
      mode: mode || "SQUAD_TEAM_3V3",
      hostId: "",
      started: false,
      blueScore: 0,
      redScore: 0,
      timeRemaining: 180,
      players: new Map()
    });
  }
  return rooms.get(code);
}

const server = http.createServer((req, res) => {
  res.writeHead(200, { "Content-Type": "text/plain" });
  res.end("Reality War AR Authoritative WebSocket Server Online\n");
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
      respawn: p.respawnSec, cal: p.cal,
      px: p.pos.x, py: p.pos.y, pz: p.pos.z,
      fx: p.fwd.x, fy: p.fwd.y, fz: p.fwd.z
    });
  }
  broadcast(room, {
    type: "STATE",
    roomCode: room.code,
    mode: room.mode,
    started: room.started,
    hostId: room.hostId,
    blueScore: room.blueScore,
    redScore: room.redScore,
    timeSec: Math.ceil(room.timeRemaining),
    players
  });
}

wss.on("connection", (ws) => {
  let currentRoom = null;
  let currentPlayer = null;

  ws.on("message", (raw) => {
    let msg;
    try { msg = JSON.parse(raw.toString()); } catch { return; }

    if (msg.type === "JOIN") {
      const code = (msg.roomCode || "1001").toString().slice(0, 8);
      const room = getOrCreateRoom(code, msg.mode);
      if (room.players.size >= 6) {
        ws.send(JSON.stringify({ type: "ERROR", msg: "Room full (6/6)" }));
        ws.close();
        return;
      }
      const id = crypto.randomBytes(4).toString("hex");
      const usedSlots = new Set([...room.players.values()].map(p => p.slot));
      let slot = 0;
      while (usedSlots.has(slot) && slot < 6) slot++;

      let team = "NONE";
      if (room.mode === "SQUAD_TEAM_3V3") {
        const blues = [...room.players.values()].filter(p => p.team === "BLUE").length;
        const reds = [...room.players.values()].filter(p => p.team === "RED").length;
        team = (msg.team === "RED" && reds < 3) ? "RED" : (blues < 3 ? "BLUE" : "RED");
      }

      const player = {
        id, ws, slot, team,
        name: (msg.name || "AGENT").toString().slice(0, 14).toUpperCase(),
        weaponId: msg.weaponId || "aether_x9",
        hp: MAX_HP, kills: 0, deaths: 0, score: 0, respawnSec: 0, cal: false,
        pos: { x: 0, y: 0, z: 0 }, fwd: { x: 0, y: 0, z: -1 }, lastFireMs: 0
      };
      room.players.set(id, player);
      if (!room.hostId) room.hostId = id;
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
    } else if (msg.type === "START_MATCH" && currentPlayer.id === currentRoom.hostId) {
      currentRoom.started = true;
      currentRoom.blueScore = 0;
      currentRoom.redScore = 0;
      currentRoom.timeRemaining = 180;
      for (const p of currentRoom.players.values()) {
        p.hp = MAX_HP; p.kills = 0; p.deaths = 0; p.score = 0; p.respawnSec = 0;
      }
      broadcast(currentRoom, { type: "MATCH_START", roomCode: currentRoom.code, mode: currentRoom.mode });
      broadcastState(currentRoom);
    } else if (msg.type === "POSE") {
      currentPlayer.pos = { x: +msg.px || 0, y: +msg.py || 0, z: +msg.pz || 0 };
      currentPlayer.fwd = { x: +msg.fx || 0, y: +msg.fy || 0, z: +msg.fz || -1 };
      if (msg.weaponId) currentPlayer.weaponId = msg.weaponId;
    } else if (msg.type === "CALIBRATED") {
      currentPlayer.cal = !!msg.value;
    } else if (msg.type === "TEAM_SWITCH" && currentRoom.mode === "SQUAD_TEAM_3V3") {
      if (msg.team === "BLUE" || msg.team === "RED") {
        const count = [...currentRoom.players.values()].filter(p => p.team === msg.team).length;
        if (count < 3) { currentPlayer.team = msg.team; broadcastState(currentRoom); }
      }
    } else if (msg.type === "FIRE" && currentRoom.started && currentPlayer.hp > 0) {
      const w = WEAPONS[msg.weaponId] || WEAPONS.aether_x9;
      const now = Date.now();
      if (now - currentPlayer.lastFireMs < w.minMs) return;
      currentPlayer.lastFireMs = now;

      const ox = +msg.ox || 0, oy = +msg.oy || 0, oz = +msg.oz || 0;
      let dx = +msg.dx || 0, dy = +msg.dy || 0, dz = +msg.dz || -1;
      const dlen = Math.hypot(dx, dy, dz) || 1;
      dx /= dlen; dy /= dlen; dz /= dlen;

      let victim = null;
      let bestDist = w.range;
      const rHit = 0.52;

      for (const t of currentRoom.players.values()) {
        if (t.id === currentPlayer.id || t.hp <= 0) continue;
        if (currentRoom.mode === "SQUAD_TEAM_3V3" && t.team === currentPlayer.team) continue;
        const ocx = ox - t.pos.x, ocy = oy - t.pos.y, ocz = oz - t.pos.z;
        const b = ocx * dx + ocy * dy + ocz * dz;
        const c = (ocx * ocx + ocy * ocy + ocz * ocz) - rHit * rHit;
        const disc = b * b - c;
        if (disc >= 0) {
          const dist = -b - Math.sqrt(disc);
          if (dist > 0.15 && dist < bestDist) { bestDist = dist; victim = t; }
        }
      }

      const endX = victim ? ox + dx * bestDist : ox + dx * Math.min(w.range, 30);
      const endY = victim ? oy + dy * bestDist : oy + dy * Math.min(w.range, 30);
      const endZ = victim ? oz + dz * bestDist : oz + dz * Math.min(w.range, 30);
      let isKill = false;

      if (victim) {
        const dmg = w.pellets > 1 ? Math.round(w.dmg * w.pellets * Math.max(0.45, 1 - (bestDist / w.range) * 0.45)) : w.dmg;
        victim.hp = Math.max(0, victim.hp - dmg);
        if (victim.hp === 0) {
          isKill = true;
          victim.deaths++;
          victim.respawnSec = 3.0;
          currentPlayer.kills++;
          currentPlayer.score += 200;
          if (currentRoom.mode === "SQUAD_TEAM_3V3") {
            if (currentPlayer.team === "BLUE") currentRoom.blueScore++; else currentRoom.redScore++;
          }
          broadcast(currentRoom, { type: "FEED", msg: `${currentPlayer.name} [${w.name}] ELIMINATED ${victim.name}` });
        } else {
          currentPlayer.score += 15;
        }
        if (victim.ws.readyState === 1) {
          victim.ws.send(JSON.stringify({ type: "DAMAGED", by: currentPlayer.name, dmg, hp: victim.hp }));
        }
      }

      broadcast(currentRoom, {
        type: "LASER_FX",
        shooterId: currentPlayer.id,
        weaponId: msg.weaponId || "aether_x9",
        sx: +msg.mx || ox, sy: +msg.my || oy, sz: +msg.mz || oz,
        ex: endX, ey: endY, ez: endZ,
        isHit: !!victim, isKill, victimId: victim ? victim.id : ""
      });
    }
  });

  ws.on("close", () => {
    if (currentRoom && currentPlayer) {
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
    if (room.started) {
      room.timeRemaining = Math.max(0, room.timeRemaining - 0.05);
      for (const p of room.players.values()) {
        if (p.respawnSec > 0) {
          p.respawnSec = Math.max(0, p.respawnSec - 0.05);
          if (p.respawnSec === 0) p.hp = MAX_HP;
        }
      }
      if (room.timeRemaining === 0) {
        room.started = false;
        broadcast(room, { type: "MATCH_END", summary: `MATCH OVER (BLUE ${room.blueScore} - ${room.redScore} RED)` });
      }
    }
    if (room.players.size > 0) broadcastState(room);
  }
}, 50);

server.listen(PORT, () => console.log(`Reality War AR Server running on port ${PORT}`));
