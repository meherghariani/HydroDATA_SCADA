#!/usr/bin/env python3
"""
data_bridge.py — Temporary ESP32 Data Bridge
=============================================
The ESP32 firmware currently writes to the OLD root-level path:
    /water_data/current
The Android app now reads from the NEW nested path:
    /users/{OPERATOR_UID}/water_data/current
This script bridges the gap in real-time by listening to the old path
and immediately mirroring every update to the correct nested user path.
Run this alongside your other Python workers until the ESP32 firmware
has been flashed with the updated DEVICE_UID.
Usage:
  1. Set OPERATOR_UID below to your operator/society Firebase Auth UID.
     (Firebase Console → Authentication → Users → UID column)
  2. Place serviceAccountKey.json in the same folder.
  3. python data_bridge.py
"""
import sys
import time
import logging
import firebase_admin
from firebase_admin import credentials, db
# ─── Logging ──────────────────────────────────────────────────────────────────
logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s [BRIDGE] %(message)s",
    handlers=[logging.StreamHandler(sys.stdout)]
)
logger = logging.getLogger("DataBridge")
# ─── Configuration ────────────────────────────────────────────────────────────
CREDENTIALS_PATH = "serviceAccountKey.json"
DATABASE_URL     = "https://fir-pfe-a7c01-default-rtdb.europe-west1.firebasedatabase.app/"
# !! SET THIS before running !!
# This is the Firebase Auth UID of the operator/society account.
# Find it: Firebase Console → Authentication → Users → UID column.
OPERATOR_UID = "PASTE_OPERATOR_UID_HERE"
# Derived paths
OLD_PATH = "water_data/current"                                    # ESP32 writes here
NEW_PATH = f"users/{OPERATOR_UID}/water_data/current"             # Android reads here
# ─── Firebase Init ────────────────────────────────────────────────────────────
def initialize_firebase():
    import os
    if not os.path.exists(CREDENTIALS_PATH):
        logger.error(f"'{CREDENTIALS_PATH}' not found. Place it in the same folder.")
        sys.exit(1)
    try:
        app = firebase_admin.initialize_app(
            credentials.Certificate(CREDENTIALS_PATH),
            {"databaseURL": DATABASE_URL},
            name="data_bridge"
        )
        logger.info("Firebase connected.")
        return app
    except ValueError:
        return firebase_admin.get_app("data_bridge")
# ─── Bridge Callback ─────────────────────────────────────────────────────────
def on_sensor_update(event):
    """
    Fires whenever the ESP32 writes a new value to /water_data/current.
    Immediately copies the data to users/{OPERATOR_UID}/water_data/current.
    """
    data = event.data
    # Ignore delete events or empty payloads
    if not data or not isinstance(data, dict):
        return
    ph  = data.get("ph")
    tds = data.get("tds")
    if ph is None and tds is None:
        return
    # Build the update payload (only include keys that are present)
    payload = {}
    if ph  is not None:
        payload["ph"]  = float(ph)
    if tds is not None:
        payload["tds"] = int(tds)
    try:
        db.reference(
            NEW_PATH,
            app=firebase_admin.get_app("data_bridge")
        ).update(payload)
        logger.info(
            f"✅ Mirrored → {NEW_PATH} | "
            f"pH: {payload.get('ph', '—')} | TDS: {payload.get('tds', '—')} ppm"
        )
    except Exception as e:
        logger.error(f"❌ Failed to write to new path: {e}")
# ─── Main ─────────────────────────────────────────────────────────────────────
def main():
    if OPERATOR_UID == "PASTE_OPERATOR_UID_HERE":
        logger.error(
            "OPERATOR_UID is not set!\n"
            "  1. Open data_bridge.py\n"
            "  2. Set OPERATOR_UID to the operator/society Firebase Auth UID\n"
            "  3. Run again."
        )
        sys.exit(1)
    initialize_firebase()
    logger.info("=" * 55)
    logger.info("  HYDRO-DATA Data Bridge Starting")
    logger.info("=" * 55)
    logger.info(f"  Listening : /{OLD_PATH}")
    logger.info(f"  Mirroring : /{NEW_PATH}")
    logger.info("=" * 55)
    # Attach listener to the old ESP32 path
    old_ref  = db.reference(OLD_PATH, app=firebase_admin.get_app("data_bridge"))
    listener = old_ref.listen(on_sensor_update)
    logger.info("Bridge is active. Press Ctrl+C to stop.")
    try:
        while True:
            time.sleep(1)
    except KeyboardInterrupt:
        logger.info("Shutting down bridge...")
        listener.close()
        logger.info("Bridge stopped.")
if __name__ == "__main__":
    main()
