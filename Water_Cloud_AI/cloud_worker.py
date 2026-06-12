import time
import smtplib
import logging
import firebase_admin

from firebase_admin import credentials, db, auth
from email.mime.multipart import MIMEMultipart
from email.mime.text import MIMEText

import numpy as np
from sklearn.linear_model import LinearRegression
from sklearn.preprocessing import PolynomialFeatures

# ─────────────────────────────────────────────────────────────────────────────
# LOGGING CONFIG
# ─────────────────────────────────────────────────────────────────────────────
logging.basicConfig(
    level=logging.INFO,
    format='%(asctime)s | %(levelname)s | %(message)s'
)

# ─────────────────────────────────────────────────────────────────────────────
# DEVICE LOCATION — must match ESP32, dashboard, and Firebase tree
# ─────────────────────────────────────────────────────────────────────────────
COMPANY = "Sagemcom"
SITE    = "Sagemcom_Kram"
STATION = "Station_1"
BASE    = f"water_data/{COMPANY}/{SITE}/{STATION}"

# ─────────────────────────────────────────────────────────────────────────────
# FIREBASE INIT
# ─────────────────────────────────────────────────────────────────────────────
try:
    if not firebase_admin._apps:
        cred = credentials.Certificate("serviceAccountKey.json")
        firebase_admin.initialize_app(cred, {
            'databaseURL': 'https://fir-pfe-a7c01-default-rtdb.europe-west1.firebasedatabase.app/'
        })
    logging.info("✅ Firebase connected successfully.")
except Exception as e:
    logging.error(f"❌ Firebase initialization failed: {e}")
    exit()

print("=" * 60)
print("   HYDRO-DATA Cloud AI Worker Started (Polynomial Engine)")
print(f"   Target: {BASE}")
print("=" * 60)

# ─────────────────────────────────────────────────────────────────────────────
# SMTP CONFIG
# ─────────────────────────────────────────────────────────────────────────────
SMTP_SENDER_EMAIL    = "hydrodatascada@gmail.com"
SMTP_SENDER_PASSWORD = "brtl afoe xrxh lsuo"
SMTP_HOST            = "smtp.gmail.com"
SMTP_PORT            = 587

# ─────────────────────────────────────────────────────────────────────────────
# SENSOR VALIDATION LIMITS & COOLDOWN
# ─────────────────────────────────────────────────────────────────────────────
ALERT_COOLDOWN_MINUTES = 1
_last_alert_sent_time  = 0

VALID_PH_MIN  = 2.5
VALID_PH_MAX  = 13.0
VALID_TDS_MIN = 1
VALID_TDS_MAX = 2000
VALID_EC_MIN  = 0
VALID_EC_MAX  = 2000   # ✅ FIXED: rejects old double-EC entries (old data had EC=TDS*2)

MIN_VALID_POINTS   = 5
MAX_HISTORY_POINTS = 100

# ─────────────────────────────────────────────────────────────────────────────
# FETCH ALL REGISTERED USERS
# ─────────────────────────────────────────────────────────────────────────────
def fetch_all_user_emails():
    user_list = []
    try:
        page = auth.list_users()
        while page:
            for user_record in page.users:
                if user_record.email:
                    user_list.append({
                        'email': user_record.email,
                        'name': user_record.display_name or "HYDRO-DATA User"
                    })
            page = page.get_next_page()
        logging.info(f"📧 Found {len(user_list)} registered user(s).")
    except Exception as e:
        logging.error(f"❌ Failed to fetch users: {e}")
    return user_list

# ─────────────────────────────────────────────────────────────────────────────
# BUILD HTML EMAIL
# ─────────────────────────────────────────────────────────────────────────────
def build_email_html(
    user_name, predicted_ph, predicted_tds, predicted_ec,
    current_ph, current_tds, current_ec,
    min_ph, max_ph, min_tds, max_tds, min_ec, max_ec,
    issues, timestamp
):
    issues_html = "".join(
        f"<li style='margin-bottom:6px;'>{issue}</li>"
        for issue in issues
    )
    return f"""
    <html>
    <body style="font-family:Arial; background:#f4f6f9; padding:20px;">
        <div style="max-width:700px; margin:auto; background:white; border-radius:12px; overflow:hidden; box-shadow:0 2px 10px rgba(0,0,0,0.1);">
            <div style="background:#1565C0; padding:25px;">
                <h1 style="color:white; margin:0;">💧 HYDRO-DATA SCADA</h1>
                <p style="color:#BBDEFB; margin-top:5px;">Predictive Water Quality Alert</p>
            </div>
            <div style="padding:30px;">
                <p>Hello <strong>{user_name}</strong>,</p>
                <p>The monitoring engine detected an issue with your water quality.</p>

                <h3 style="color:#1565C0;">📊 Current Readings</h3>
                <table style="width:100%; border-collapse:collapse;">
                    <tr style="background:#E3F2FD;">
                        <th style="padding:10px;">Parameter</th>
                        <th style="padding:10px;">Current</th>
                        <th style="padding:10px;">Safe Range</th>
                    </tr>
                    <tr>
                        <td style="padding:10px;">pH</td>
                        <td style="padding:10px; text-align:center;">{current_ph:.2f}</td>
                        <td style="padding:10px; text-align:center;">{min_ph} - {max_ph}</td>
                    </tr>
                    <tr>
                        <td style="padding:10px;">TDS</td>
                        <td style="padding:10px; text-align:center;">{current_tds:.1f} ppm</td>
                        <td style="padding:10px; text-align:center;">{min_tds} - {max_tds} ppm</td>
                    </tr>
                    <tr>
                        <td style="padding:10px;">EC</td>
                        <td style="padding:10px; text-align:center;">{current_ec:.1f} µS/cm</td>
                        <td style="padding:10px; text-align:center;">{min_ec} - {max_ec} µS/cm</td>
                    </tr>
                </table>

                <h3 style="color:#1565C0; margin-top:25px;">🔮 Predicted Values (Polynomial Curve Model)</h3>
                <table style="width:100%; border-collapse:collapse;">
                    <tr style="background:#FFF3E0;">
                        <th style="padding:10px;">Parameter</th>
                        <th style="padding:10px;">Prediction</th>
                        <th style="padding:10px;">Status</th>
                    </tr>
                    <tr>
                        <td style="padding:10px;">pH</td>
                        <td style="padding:10px; text-align:center;">{predicted_ph:.2f}</td>
                        <td style="padding:10px; text-align:center; color:{'#D32F2F' if not (min_ph <= predicted_ph <= max_ph) else '#388E3C'};">
                            {'⚠️ Out of range' if not (min_ph <= predicted_ph <= max_ph) else '✅ Safe'}
                        </td>
                    </tr>
                    <tr>
                        <td style="padding:10px;">TDS</td>
                        <td style="padding:10px; text-align:center;">{predicted_tds:.1f} ppm</td>
                        <td style="padding:10px; text-align:center; color:{'#D32F2F' if not (min_tds <= predicted_tds <= max_tds) else '#388E3C'};">
                            {'⚠️ Out of range' if not (min_tds <= predicted_tds <= max_tds) else '✅ Safe'}
                        </td>
                    </tr>
                    <tr>
                        <td style="padding:10px;">EC</td>
                        <td style="padding:10px; text-align:center;">{predicted_ec:.1f} µS/cm</td>
                        <td style="padding:10px; text-align:center; color:{'#D32F2F' if not (min_ec <= predicted_ec <= max_ec) else '#388E3C'};">
                            {'⚠️ Out of range' if not (min_ec <= predicted_ec <= max_ec) else '✅ Safe'}
                        </td>
                    </tr>
                </table>

                <h3 style="color:#D32F2F; margin-top:25px;">🚨 Detected Issues</h3>
                <ul style="background:#FFF5F5; padding:15px 20px; border-left:4px solid #D32F2F; border-radius:5px;">
                    {issues_html}
                </ul>

                <div style="background:#E8F5E9; padding:15px; margin-top:20px; border-left:4px solid #388E3C; border-radius:5px;">
                    <strong>Recommended Action:</strong><br>
                    Check sensors, water source, and calibration matrices.
                </div>
            </div>
            <div style="background:#F5F5F5; text-align:center; padding:15px; font-size:12px; color:#777;">
                Alert generated on {timestamp}<br>
                HYDRO-DATA Predictive Engine
            </div>
        </div>
    </body>
    </html>
    """

# ─────────────────────────────────────────────────────────────────────────────
# SEND EMAILS
# ─────────────────────────────────────────────────────────────────────────────
def send_alert_emails(
    users, predicted_ph, predicted_tds, predicted_ec,
    current_ph, current_tds, current_ec,
    min_ph, max_ph, min_tds, max_tds, min_ec, max_ec, issues
):
    global _last_alert_sent_time
    now             = time.time()
    elapsed_minutes = (now - _last_alert_sent_time) / 60

    if elapsed_minutes < ALERT_COOLDOWN_MINUTES:
        logging.warning(f"⏱️ Alert cooldown active ({int(ALERT_COOLDOWN_MINUTES - elapsed_minutes)} min remaining)")
        return

    if not users:
        logging.warning("⚠️ No users found to notify.")
        return

    timestamp  = time.strftime('%Y-%m-%d %H:%M:%S')
    sent_count = 0

    try:
        with smtplib.SMTP(SMTP_HOST, SMTP_PORT) as server:
            server.ehlo()
            server.starttls()
            server.login(SMTP_SENDER_EMAIL, SMTP_SENDER_PASSWORD)
            for user in users:
                try:
                    msg            = MIMEMultipart('alternative')
                    msg['Subject'] = "⚠️ HYDRO-DATA Alert: Water Quality Issue"
                    msg['From']    = f"HYDRO-DATA <{SMTP_SENDER_EMAIL}>"
                    msg['To']      = user['email']
                    html_body      = build_email_html(
                        user['name'], predicted_ph, predicted_tds, predicted_ec,
                        current_ph, current_tds, current_ec,
                        min_ph, max_ph, min_tds, max_tds, min_ec, max_ec,
                        issues, timestamp
                    )
                    msg.attach(MIMEText(html_body, 'html'))
                    server.sendmail(SMTP_SENDER_EMAIL, user['email'], msg.as_string())
                    sent_count += 1
                    logging.info(f"✉️ Email sent to {user['email']}")
                except Exception as e:
                    logging.error(f"❌ Failed sending to {user['email']}: {e}")

        _last_alert_sent_time = time.time()
        logging.info(f"📬 Email batch complete ({sent_count}/{len(users)})")
    except Exception as e:
        logging.error(f"❌ SMTP error: {e}")

# ─────────────────────────────────────────────────────────────────────────────
# SAFE TIMESTAMP EXTRACTOR
# ─────────────────────────────────────────────────────────────────────────────
def get_safe_timestamp(record):
    try:
        return float(record.get('timestamp', 0))
    except (ValueError, TypeError):
        return 0.0

# ─────────────────────────────────────────────────────────────────────────────
# MAIN AI ANALYSIS
# ─────────────────────────────────────────────────────────────────────────────
def run_predictive_analysis():

    # SETTINGS
    settings_data = db.reference(f'{BASE}/settings').get()
    min_ph  = float(settings_data.get('min_ph',  6.5))  if settings_data else 6.5
    max_ph  = float(settings_data.get('max_ph',  8.5))  if settings_data else 8.5
    min_tds = float(settings_data.get('min_tds', 0))    if settings_data else 0
    max_tds = float(settings_data.get('max_tds', 500))  if settings_data else 500
    min_ec  = float(settings_data.get('min_ec',  0))    if settings_data else 0
    max_ec  = float(settings_data.get('max_ec',  2000)) if settings_data else 2000

    # HISTORY
    history_ref  = db.reference(f'{BASE}/history').order_by_key().limit_to_last(MAX_HISTORY_POINTS)
    history_data = history_ref.get()

    if not history_data:
        logging.warning("⏳ No history data available.")
        return

    valid_history_items = []
    if isinstance(history_data, dict):
        for record in history_data.values():
            if isinstance(record, dict):
                valid_history_items.append(record)
    elif isinstance(history_data, list):
        for record in history_data:
            if isinstance(record, dict):
                valid_history_items.append(record)

    sorted_history = sorted(valid_history_items, key=get_safe_timestamp)

    ph_history  = []
    tds_history = []
    ec_history  = []
    rejected    = 0

    for record in sorted_history:
        if 'ph' not in record or 'tds' not in record or 'ec' not in record:
            continue
        try:
            ph  = float(record['ph'])
            tds = float(record['tds'])
            ec  = float(record['ec'])
        except (ValueError, TypeError, KeyError):
            rejected += 1
            continue

        if not (VALID_PH_MIN  <= ph  <= VALID_PH_MAX):  rejected += 1; continue
        if not (VALID_TDS_MIN <= tds <= VALID_TDS_MAX): rejected += 1; continue
        if not (VALID_EC_MIN  <= ec  <= VALID_EC_MAX):  rejected += 1; continue

        ph_history.append(ph)
        tds_history.append(tds)
        ec_history.append(ec)

    # ✅ DEBUG — shows exactly what the model is feeding on
    logging.info(f"📋 Valid points: {len(ph_history)} | Rejected: {rejected}")
    if len(ec_history) >= 3:
        logging.info(f"📋 Last 5 EC  values → {ec_history[-5:]}")
        logging.info(f"📋 Last 5 TDS values → {tds_history[-5:]}")
        logging.info(f"📋 Last 5 pH  values → {ph_history[-5:]}")

    if len(ph_history) < MIN_VALID_POINTS:
        logging.warning(f"⏳ Need {MIN_VALID_POINTS} valid points. Have: {len(ph_history)}")
        return

    # POLYNOMIAL REGRESSION DEGREE 2
    X      = np.array(range(len(ph_history))).reshape(-1, 1)
    poly   = PolynomialFeatures(degree=2)
    X_poly = poly.fit_transform(X)

    model_ph  = LinearRegression()
    model_tds = LinearRegression()
    model_ec  = LinearRegression()

    model_ph.fit(X_poly,  ph_history)
    model_tds.fit(X_poly, tds_history)
    model_ec.fit(X_poly,  ec_history)

    next_step      = np.array([[len(ph_history) + 5]])
    next_step_poly = poly.transform(next_step)

    predicted_ph  = float(model_ph.predict(next_step_poly).item())
    predicted_tds = float(model_tds.predict(next_step_poly).item())
    predicted_ec  = float(model_ec.predict(next_step_poly).item())

    predicted_ph  = max(0.0,  min(14.0,    predicted_ph))
    predicted_tds = max(0.0,  min(5000.0,  predicted_tds))
    predicted_ec  = max(0.0,  min(10000.0, predicted_ec))

    current_ph  = ph_history[-1]
    current_tds = tds_history[-1]
    current_ec  = ec_history[-1]

    previous_ph  = ph_history[-2]
    previous_tds = tds_history[-2]
    previous_ec  = ec_history[-2]

    # SUDDEN CHANGE DETECTION
    sudden_change = (
        abs(current_ph  - previous_ph)  > 2   or
        abs(current_tds - previous_tds) > 300 or
        abs(current_ec  - previous_ec)  > 500
    )

    # ISSUE DETECTION
    issues     = []
    margin_ph  = 0.5
    margin_tds = (max_tds - min_tds) * 0.10 if max_tds > min_tds else 50
    margin_ec  = (max_ec  - min_ec)  * 0.10 if max_ec  > min_ec  else 100

    # pH
    if current_ph <= min_ph:
        issues.append(f"🔴 CRITICAL: pH below minimum ({current_ph:.2f})")
    elif current_ph >= max_ph:
        issues.append(f"🔴 CRITICAL: pH exceeded maximum ({current_ph:.2f})")
    elif current_ph <= (min_ph + margin_ph):
        issues.append(f"⚠️ WARNING: pH approaching minimum ({current_ph:.2f})")
    elif current_ph >= (max_ph - margin_ph):
        issues.append(f"⚠️ WARNING: pH approaching maximum ({current_ph:.2f})")
    elif predicted_ph < min_ph or predicted_ph > max_ph:
        issues.append(f"🔮 AI FORECAST: pH predicted to breach limits ({predicted_ph:.2f})")

    # TDS
    if current_tds <= min_tds and min_tds > 0:
        issues.append(f"🔴 CRITICAL: TDS at minimum ({current_tds:.1f} ppm)")
    elif current_tds >= max_tds:
        issues.append(f"🔴 CRITICAL: TDS at maximum ({current_tds:.1f} ppm)")
    elif current_tds <= (min_tds + margin_tds) and min_tds > 0:
        issues.append(f"⚠️ WARNING: TDS approaching minimum ({current_tds:.1f} ppm)")
    elif current_tds >= (max_tds - margin_tds):
        issues.append(f"⚠️ WARNING: TDS approaching maximum ({current_tds:.1f} ppm)")
    elif predicted_tds < min_tds or predicted_tds > max_tds:
        issues.append(f"🔮 AI FORECAST: TDS predicted to breach limits ({predicted_tds:.1f} ppm)")

    # EC
    if current_ec <= min_ec and min_ec > 0:
        issues.append(f"🔴 CRITICAL: EC at minimum ({current_ec:.1f} µS/cm)")
    elif current_ec >= max_ec:
        issues.append(f"🔴 CRITICAL: EC at maximum ({current_ec:.1f} µS/cm)")
    elif current_ec <= (min_ec + margin_ec) and min_ec > 0:
        issues.append(f"⚠️ WARNING: EC approaching minimum ({current_ec:.1f} µS/cm)")
    elif current_ec >= (max_ec - margin_ec):
        issues.append(f"⚠️ WARNING: EC approaching maximum ({current_ec:.1f} µS/cm)")
    elif predicted_ec < min_ec or predicted_ec > max_ec:
        issues.append(f"🔮 AI FORECAST: EC predicted to breach limits ({predicted_ec:.1f} µS/cm)")

    if sudden_change:
        issues.append("⚡ ALERT: Sudden drastic sensor variation detected!")

    # FORECAST STATUS
    if issues:
        has_critical    = any("🔴" in i for i in issues)
        forecast_status = "Critical Action Required" if has_critical else "Attention Required"
        detail          = " | ".join(issues)
        logging.warning(f"🚨 Alert: {forecast_status}")
        users = fetch_all_user_emails()
        send_alert_emails(
            users, predicted_ph, predicted_tds, predicted_ec,
            current_ph, current_tds, current_ec,
            min_ph, max_ph, min_tds, max_tds, min_ec, max_ec, issues
        )
    else:
        forecast_status = "System Stable"
        detail          = "All parameters within safe bounds"

    # WRITE AI PREDICTIONS
    db.reference(f'{BASE}/ai_predictions').set({
        'predicted_ph':     round(predicted_ph,  2),
        'predicted_tds':    round(predicted_tds, 1),
        'predicted_ec':     round(predicted_ec,  1),
        'status_forecast':  forecast_status,
        'detail':           detail,
        'data_points_used': len(ph_history),
        'last_updated':     time.strftime('%Y-%m-%d %H:%M:%S')
    })

    print("\n" + "-" * 60)
    print(f"🕒 Update Cycle @ {time.strftime('%H:%M:%S')}")
    print(f"📌 Target  → {BASE}")
    print(f"📌 Bounds  → pH {min_ph}-{max_ph} | TDS {min_tds}-{max_tds} | EC {min_ec}-{max_ec}")
    print(f"📊 Current → pH {current_ph:.2f} | TDS {current_tds:.1f} ppm | EC {current_ec:.1f} µS/cm")
    print(f"🔮 Curve   → pH {predicted_ph:.2f} | TDS {predicted_tds:.1f} ppm | EC {predicted_ec:.1f} µS/cm")
    print(f"📢 Status  → {forecast_status}")
    for issue in issues:
        print(f"   {issue}")
    print("-" * 60 + "\n")

# ─────────────────────────────────────────────────────────────────────────────
# MAIN LOOP
# ─────────────────────────────────────────────────────────────────────────────
while True:
    try:
        run_predictive_analysis()
    except Exception as e:
        logging.error(f"❌ Critical error in worker loop: {e}")
    time.sleep(30)