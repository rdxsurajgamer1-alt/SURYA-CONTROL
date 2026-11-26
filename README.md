# SURYA CONNECT (शुरुआती version 1.0)

## इस version में क्या है
- Android app: Google Sign-In, device registration (नाम, model, Android version, battery, online/offline)
- वेबसाइट: उसी Google account से login, सिर्फ़ आपके devices की list, rename, remove
- Firestore rules: हर user सिर्फ़ अपना डेटा देख सकता है
- Backend (Node.js): Firebase token verify करता है
- **Screen mirroring (v1.1):** फ़ोन की screen वेबसाइट पर live (JPEG frames, लगभग 6 fps, बिना आवाज़)
- GitHub Actions: APK बनाता है और वेबसाइट deploy करता है

## इस version में क्या नहीं है (अभी बनाना बाकी)
Remote control, File manager, SMS, Calls, Contacts, Notifications, QR/PIN pairing, WebRTC।
ये बड़े features हैं। एक-एक करके अगली बार बनाएँगे। ये अभी काम नहीं करते।
यह code मैंने build करके test नहीं किया है। पहली बार GitHub Actions में error आ सकता है; log मुझे भेजें, मैं ठीक कर दूँगा।

## Step 1: GitHub पर upload (सिर्फ़ फ़ोन से)
1. github.com पर account बनाएँ, नई repository बनाएँ (नाम: surya-connect)।
2. ZIP को फ़ोन में "Extract" करें (Files app में)।
3. GitHub में Add file > Upload files। folders सहित सारी files चुनें और upload करें।
   अगर `.github` folder नहीं दिखता तो Files app में "hidden files दिखाएँ" चालू करें।
   (वरना repository में Add file > Create new file में नाम `.github/workflows/build.yml` लिखकर content paste करें।)

## Step 2: Firebase
1. console.firebase.google.com > Add project।
2. Build > Authentication > Get started > Sign-in method > Google > Enable।
3. Build > Firestore Database > Create database। फिर Rules tab में `firebase/firestore.rules` का content paste करके Publish।
4. Project settings > Add app > Android। Package name: `com.suryaconnect.manager`।
5. SHA-1 और SHA-256 डालना ज़रूरी है (नीचे Step 3)। फिर `google-services.json` download करें।
6. Project settings > Add app > Web। मिली config को `web-dashboard/firebase-config.js` में paste करें (GitHub में file खोलकर पेंसिल आइकन से edit)।
7. Authentication > Settings > Authorized domains में अपनी साइट `USERNAME.github.io` जोड़ें।

## Step 3: SHA-1 / SHA-256
Debug APK की key हर GitHub build पर बदल सकती है, इसलिए पहले एक बार build चलाएँ और नीचे वाला step जोड़ें, या
Android Studio वाले किसी दोस्त से `./gradlew signingReport` चलवाएँ। बिना SHA-1 के Google Sign-In "error 10 / 12500" देगा।
(एक fixed key चाहिए तो मुझसे कहें, मैं workflow में fixed debug keystore जोड़ दूँगा।)

## Step 4: Secret जोड़ें
Repository > Settings > Secrets and variables > Actions > New secret:
नाम `GOOGLE_SERVICES_JSON`, value = `google-services.json` का पूरा text।

## Step 5: APK बनाएँ
Actions tab > "Build SURYA CONNECT" > Run workflow। हरा ✓ आने पर run खोलें, नीचे Artifacts से `SuryaConnect-debug-apk` download करें (ZIP में APK है)।
APK install करने के लिए फ़ोन में "Install unknown apps" की अनुमति दें।

## Step 6: वेबसाइट
Settings > Pages > Source: **GitHub Actions** चुनें। फिर workflow चलाएँ।
साइट का पता: `https://USERNAME.github.io/REPO-NAME/`

## Step 7: जोड़ना
Android app में Google से Sign in करें > Chrome में अपनी साइट खोलें > उसी account से Sign in करें > device दिखेगा।

## Screen mirroring चलाने के लिए Backend deploy करना ज़रूरी है
वेबसाइट https पर है, इसलिए server भी https/wss वाला होना चाहिए। फ़ोन से सबसे आसान रास्ता: Render.com (free)
1. render.com पर GitHub से login करें > New > Web Service > अपनी repository चुनें।
2. Root Directory: `backend`, Build Command: `npm install`, Start Command: `node server.js`
3. Environment variable `SERVICE_ACCOUNT` = Firebase > Project settings > Service accounts > Generate new private key वाली JSON का पूरा text (इसे किसी को न दें, GitHub में कभी न डालें)।
4. Deploy के बाद मिला URL (जैसे `https://surya-xxxx.onrender.com`) app और वेबसाइट दोनों में डालें।
5. Android app में URL डालें > **Start screen mirroring** > अनुमति दें। फिर वेबसाइट पर device के **Mirror** बटन पर टैप करें।
हर बार नई अनुमति माँगी जाएगी और notification में Stop बटन दिखेगा। Render free plan कुछ देर बाद सो जाता है; पहला connection धीमा हो सकता है।

### Mirroring की सीमाएँ
screen rotate करने पर आकार नहीं बदलता (फ़ोन को वैसे ही रखकर Start करें), आवाज़ नहीं है, और Remote control (touch) अभी नहीं है।

## Backend (वैकल्पिक नोट)
`backend/` को Render/Railway जैसी जगह hosted करना पड़ता है और Firebase service account key चाहिए। अभी वेबसाइट को इसकी ज़रूरत नहीं है।
