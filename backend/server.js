// Firebase ID token verify करने वाला सर्वर। चलाने से पहले:
// GOOGLE_APPLICATION_CREDENTIALS=serviceAccount.json (Firebase service account key, खुद download करें)
const express = require("express");
const admin = require("firebase-admin");
// Render आदि पर SERVICE_ACCOUNT (JSON text) environment variable डालें
admin.initializeApp(process.env.SERVICE_ACCOUNT
  ? { credential: admin.credential.cert(JSON.parse(process.env.SERVICE_ACCOUNT)) } : undefined);
const app = express();
async function auth(req, res, next) {
  const t = (req.headers.authorization || "").replace("Bearer ", "");
  try { req.uid = (await admin.auth().verifyIdToken(t)).uid; next(); }
  catch { res.status(401).json({ error: "invalid token" }); }
}
app.get("/health", (_, r) => r.json({ ok: true }));
// सिर्फ़ token वाले UID के devices लौटाता है
app.get("/api/devices", auth, async (req, res) => {
  const s = await admin.firestore().collection("users").doc(req.uid).collection("devices").get();
  res.json(s.docs.map(d => ({ id: d.id, ...d.data() })));
});

// ---- Screen mirroring relay (WebSocket) ----
const http = require("http");
const { WebSocketServer } = require("ws");
const server = http.createServer(app);
const wss = new WebSocketServer({ server, path: "/ws" });
const rooms = new Map(); // "uid:deviceId" -> { device, viewers }
wss.on("connection", (ws, req) => {
  const q = new URL(req.url, "http://x").searchParams;
  const role = q.get("role"), dev = q.get("deviceId") || "";
  let room = null;
  const timer = setTimeout(() => ws.close(), 10000);
  ws.on("message", async (data, isBinary) => {
    if (!room) {
      try {
        const { token } = JSON.parse(data.toString());
        const uid = (await admin.auth().verifyIdToken(token)).uid;
        const d = await admin.firestore().collection("users").doc(uid).collection("devices").doc(dev).get();
        if (!d.exists) throw new Error("unknown device");
        const key = uid + ":" + dev; // अलग UID = अलग room
        room = rooms.get(key) || { device: null, viewers: new Set() };
        rooms.set(key, room);
        clearTimeout(timer);
        if (role === "device") { if (room.device) room.device.close(); room.device = ws; }
        else if (role === "viewer") room.viewers.add(ws);
        else throw new Error("bad role");
        ws.send("ok");
      } catch { ws.close(); }
      return;
    }
    if (role === "device" && isBinary) for (const v of room.viewers) if (v.readyState === 1) v.send(data, { binary: true });
  });
  ws.on("close", () => {
    clearTimeout(timer);
    if (!room) return;
    if (role === "device" && room.device === ws) { room.device = null; for (const v of room.viewers) v.close(); }
    else room.viewers.delete(ws);
  });
});
server.listen(process.env.PORT || 3000, () => console.log("running"));
