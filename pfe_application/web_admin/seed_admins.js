/**
 * seed_admins.js
 * -----------------------------------------------------------------------
 * Run ONCE to create the 3 company admin accounts in Firebase.
 *
 * Admin credentials created:
 *  ┌──────────────────────────────────────────────────────────────┐
 *  │ Company   │ Email                        │ Password          │
 *  ├──────────────────────────────────────────────────────────────┤
 *  │ Sagemcom  │ admin.sagemcom@hydrodata.com  │ Admin@Sagemcom1   │
 *  │ Nestle    │ admin.nestle@hydrodata.com    │ Admin@Nestle1     │
 *  │ Said      │ admin.said@hydrodata.com      │ Admin@Said1       │
 *  └──────────────────────────────────────────────────────────────┘
 *
 * Usage:
 *   node seed_admins.js
 * -----------------------------------------------------------------------
 */

const https = require("https");

// ── Firebase project config ──────────────────────────────────────────────
const API_KEY    = "AIzaSyAsCtmQiTvpciFuydLqC-XONVN-UgCqr8o";
const DB_URL     = "https://fir-pfe-a7c01-default-rtdb.europe-west1.firebasedatabase.app";

// ── Admin accounts to create ─────────────────────────────────────────────
const ADMINS = [
  { company: "Sagemcom", email: "admin.sagemcom@hydrodata.com", password: "Admin@Sagemcom1" },
  { company: "Nestle",   email: "admin.nestle@hydrodata.com",   password: "Admin@Nestle1"   },
  { company: "Said",     email: "admin.said@hydrodata.com",     password: "Admin@Said1"     },
];

// ── Helpers ──────────────────────────────────────────────────────────────
function httpsRequest(options, body) {
  return new Promise((resolve, reject) => {
    const req = https.request(options, (res) => {
      let data = "";
      res.on("data", (chunk) => (data += chunk));
      res.on("end", () => {
        try { resolve({ status: res.statusCode, body: JSON.parse(data) }); }
        catch (e) { resolve({ status: res.statusCode, body: data }); }
      });
    });
    req.on("error", reject);
    if (body) req.write(JSON.stringify(body));
    req.end();
  });
}

async function createAuthUser(email, password) {
  const res = await httpsRequest(
    {
      hostname: "identitytoolkit.googleapis.com",
      path: `/v1/accounts:signUp?key=${API_KEY}`,
      method: "POST",
      headers: { "Content-Type": "application/json" },
    },
    { email, password, returnSecureToken: true }
  );

  if (res.status !== 200) {
    // If account already exists, sign in instead to get the uid
    if (res.body.error && res.body.error.message === "EMAIL_EXISTS") {
      console.log(`  ↩  ${email} already exists — fetching UID via sign-in...`);
      return await signInAuthUser(email, password);
    }
    throw new Error(`Auth error: ${JSON.stringify(res.body.error)}`);
  }
  return { uid: res.body.localId, idToken: res.body.idToken };
}

async function signInAuthUser(email, password) {
  const res = await httpsRequest(
    {
      hostname: "identitytoolkit.googleapis.com",
      path: `/v1/accounts:signInWithPassword?key=${API_KEY}`,
      method: "POST",
      headers: { "Content-Type": "application/json" },
    },
    { email, password, returnSecureToken: true }
  );
  if (res.status !== 200) throw new Error(`Sign-in error: ${JSON.stringify(res.body.error)}`);
  return { uid: res.body.localId, idToken: res.body.idToken };
}

async function writeUserProfile(uid, idToken, profile) {
  // Use the idToken to authenticate the RTDB write
  const body = JSON.stringify(profile);
  const path = `/users/${uid}.json?auth=${idToken}`;

  const res = await httpsRequest(
    {
      hostname: new URL(DB_URL).hostname,
      path,
      method: "PUT",
      headers: {
        "Content-Type": "application/json",
        "Content-Length": Buffer.byteLength(body),
      },
    },
    profile
  );

  if (res.status !== 200) throw new Error(`DB write error: ${JSON.stringify(res.body)}`);
  return res.body;
}

// ── Main ─────────────────────────────────────────────────────────────────
(async () => {
  console.log("\n╔══════════════════════════════════════════╗");
  console.log("║     HYDRO-DATA  Admin Account Seeder    ║");
  console.log("╚══════════════════════════════════════════╝\n");

  for (const admin of ADMINS) {
    console.log(`► Processing admin for [${admin.company}]...`);
    try {
      // 1. Create / retrieve Firebase Auth account
      const { uid, idToken } = await createAuthUser(admin.email, admin.password);
      console.log(`  ✔ Auth account ready  UID: ${uid}`);

      // 2. Write /users/{uid} profile node with admin role
      const profile = {
        uid,
        email:     admin.email,
        company:   admin.company,
        role:      "admin",
        status:    "approved",
        createdAt: Date.now(),
      };

      await writeUserProfile(uid, idToken, profile);
      console.log(`  ✔ Database profile written\n`);
    } catch (err) {
      console.error(`  ✘ Failed for ${admin.email}: ${err.message}\n`);
    }
  }

  console.log("══════════════════════════════════════════");
  console.log("  Done! Admin credentials summary:");
  console.log("══════════════════════════════════════════");
  for (const a of ADMINS) {
    console.log(`  [${a.company.padEnd(8)}]  ${a.email}  /  ${a.password}`);
  }
  console.log("══════════════════════════════════════════\n");
})();
