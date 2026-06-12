# Water Quality Monitor 💧

A secure, real-time Android application designed to monitor water quality metrics directly from hardware sensors. Built with modern Android UI principles, Firebase integration, and background processing.

## 🚀 Features

*   **Real-time Data Dashboard**: Live monitoring of water **Conductivity (µS/cm)** and **Water Quality (%)**, pushed instantly from hardware sensors.
*   **Intelligent Status Badges**: Automatic evaluation of water quality (`Safe`, `Warning`, `Danger`) based on sensor readings.
*   **Background Monitoring**: Uses `WorkManager` to silently check water metrics every 15 minutes, even when the app is closed.
*   **High-Priority Alerts**: Triggers instant Android notifications if the water quality drops below the 50% safety threshold.
*   **Historical Graphing**: A built-in history screen that visualizes the last 24 hours of water quality data using `MPAndroidChart`.
*   **Secure Authentication**: Features Firebase Email/Password authentication, complete with auto-login capabilities and extensive input validation.
*   **Modern UI/UX**: Premium interface with gradient backgrounds, soft shadows, custom Lottie animations, button ripple effects, and dynamic card pulses when data updates.

## 🛠 Tech Stack
*   **Language**: Java
*   **UI**: XML (Traditional Android Views), Material Components
*   **Backend & Auth**: Firebase Realtime Database & Firebase Authentication
*   **Background Tasks**: AndroidX WorkManager
*   **Graphing**: MPAndroidChart
*   **Animations**: Lottie by Airbnb

## ⚙️ How to Run the Project Locally

Because this project relies on Firebase, the `google-services.json` file is **not** included in this repository for security reasons. To get the app running on your machine, follow these steps:

### 1. Clone the repository
```bash
git clone <your-repo-url>
cd pfe_application
```

### 2. Set up Firebase
1. Go to the [Firebase Console](https://console.firebase.google.com/) and create a new project.
2. Register a new Android App within the project.
   *   **Package Name**: `com.example.application`
3. Download the generated `google-services.json` file.
4. Move the `google-services.json` file into the `app/` directory of this project:
   `pfe_application/app/google-services.json`

### 3. Configure Firebase Services
1. **Authentication**: In your Firebase Console, enable the **Email/Password** sign-in method.
2. **Realtime Database**: Create a database and set up the following security rules:
    ```json
    {
      "rules": {
        "sensor_data": {
          ".read": "auth != null",
          ".write": false
        },
        "history": {
          ".read": "auth != null",
          ".write": false
        }
      }
    }
    ```
3. *(Optional)* Add some dummy data to your database via the console to test the UI:
    ```json
    {
      "sensor_data": {
        "conductivity": 450,
        "waterQuality": 82
      }
    }
    ```

### 4. Build and Run
Open the project in **Android Studio**, let Gradle sync the dependencies, and hit Run (Shift + F10)!

---
*Note: This app is configured with ProGuard/R8 for release builds to ensure code minification and security.*
