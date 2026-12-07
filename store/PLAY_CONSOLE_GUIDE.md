# SnoreTrack 上架 Google Play 指南

所有商店素材都在 `fastlane/metadata/android/<語系>/`，資料夾結構符合 fastlane supply，可以手動上傳，也可以之後用 `fastlane supply` 自動上傳。

| 語系資料夾 | Play Console 語言 |
|---|---|
| `en-US` | English (United States) — 預設語言 |
| `zh-TW` | 中文（繁體） |
| `zh-CN` | 中文（简体） |
| `ja-JP` | 日本語 |
| `ko-KR` | 한국어 |

每個語系裡有：

| 檔案 | Play Console 欄位 | 規格 |
|---|---|---|
| `title.txt` | 應用程式名稱 | ≤ 30 字（已檢查） |
| `short_description.txt` | 簡短說明 | ≤ 80 字（已檢查） |
| `full_description.txt` | 完整說明 | ≤ 4000 字（已檢查） |
| `images/icon.png` | 應用程式圖示 | 512×512，32 位元 PNG |
| `images/featureGraphic.png` | 主題圖片 | 1024×500 PNG |
| `images/phoneScreenshots/1–5.png` | 手機螢幕截圖 | 1080×1920（9:16），5 張 |

截圖是用 App 真正的畫面（Robolectric 執行實際的 Compose 介面）配上範例資料產生的，不是設計稿。要重新產生：

```bash
./gradlew :app:testDebugUnitTest --tests '*StoreScreenshots*' -Pscreenshots=true
python3 store/tools/frames.py store/raw fastlane/metadata/android      # 加上標題外框
python3 store/tools/graphics.py fastlane/metadata/android              # 圖示與主題圖片
```

---

## 1. 先做好上傳金鑰並建置 AAB

Google Play 只接受用你自己的上傳金鑰簽署的 App Bundle（.aab），不接受目前的 debug 簽章。

1. 在你自己的電腦產生上傳金鑰（只做一次，**金鑰與密碼要備份好，遺失就無法更新 App**）：
   ```bash
   keytool -genkeypair -v -keystore snoretrack-upload.jks -alias upload -keyalg RSA -keysize 2048 -validity 10000
   ```
2. 在專案根目錄建立 `keystore.properties`（已列在 .gitignore，不會被 commit）：
   ```
   storeFile=/完整路徑/snoretrack-upload.jks
   storePassword=你設的密碼
   keyAlias=upload
   keyPassword=你設的密碼
   ```
3. 建置：`./gradlew :app:bundleRelease` → `app/build/outputs/bundle/release/app-release.aab`
4. 第一次上傳時選擇使用「Play 應用程式簽署」（Play App Signing），Google 會保管正式簽署金鑰。

---

## 2. 建立應用程式

- 應用程式名稱：SnoreTrack: Snore Recorder
- 預設語言：English (United States)
- 應用程式或遊戲：應用程式
- 免費或付費：免費
- 類別：**健康與健身（Health & Fitness）**
- 標記：Sleep、Health（依 Console 可選的項目）
- 聯絡電子郵件：填你的信箱（也要填進隱私權政策，見下方）

---

## 3. 隱私權政策（必填）

檔案：`docs/privacy-policy.html`（英、繁、簡、日、韓五語）。

1. **先把檔案裡的 `CONTACT_EMAIL`（共 5 處）換成你的聯絡信箱。**
2. 放到一個公開網址，Play Console 填那個網址。可行做法：
   - 建一個公開的小 repo（例如 `owenstudio-privacy`），把檔案放進去並開啟 GitHub Pages。SnoreTrack 原始碼 repo 是私人的，私人 repo 的 Pages 需要付費方案。
   - 或放在你任何公開的網站／Google Sites。

---

## 4. 「應用程式內容」各項聲明（建議答案）

**廣告**：否，不含廣告。

**應用程式存取權**：所有功能都不需要特殊存取權即可使用（沒有登入）。

**內容分級（IARC 問卷）**：類別選「實用工具、生產力、通訊或其他」；暴力、性、粗俗語言、受管制物品、賭博、使用者互動、分享位置、數位購買全部答「否」。預期結果：全年齡／3+。

**目標對象**：建議只勾 **18 歲以上**。若勾選含 13 歲以下的年齡層，會套用「家庭」政策，審查較嚴。App 沒有任何吸引兒童的內容。

**資料安全性（Data safety）**：
- 你的應用程式是否收集或分享任何必要的使用者資料類型？→ **否**
- 理由（自己確認用）：App 沒有網路權限（Manifest 沒有 INTERNET），錄音與結果只在裝置上處理與儲存，從不傳出。依 Google 定義，只在裝置上處理、不傳出裝置的資料不算「收集」。
- 使用者匯出的備份檔是使用者自己選擇存放位置，不屬於開發者收集。

**健康應用程式聲明**：勾選與睡眠相關的功能項目（例如睡眠追蹤／睡眠管理），並說明「不是醫療器材，不提供診斷」。商店說明與 App 內都已有免責聲明。

**前景服務權限聲明**（targetSdk 34 以上必填；位置：監控與改善 → 應用程式內容 → 前景服務權限，每個權限一份：功能說明、被延後／中斷的影響、影片連結、用途）：

- `FOREGROUND_SERVICE_MICROPHONE`
  - 用途類型：**Background Audio Access**
  - 說明（可直接貼）：
    > SnoreTrack records audio overnight to detect snoring. The user explicitly starts a recording by tapping "Start" before going to sleep and stops it in the morning (or it stops automatically after the user-selected time). The microphone must keep capturing while the screen is off, so a microphone foreground service with an ongoing notification (with Stop actions) runs only for the duration of that user-initiated recording. If the service were stopped, the night's recording and snore detection would be lost.
  - 影片：用手機錄一段 30–60 秒的螢幕錄影，上傳到 YouTube（不公開）後貼連結。內容：打開 App → 按「開始」→ 允許麥克風 → 回到桌面或關螢幕，下拉通知列顯示錄音通知 → 回到 App 按「停止並查看結果」。

- `FOREGROUND_SERVICE_DATA_SYNC`
  - 用途類型：**Local processing: Import or export**（備份／還原是寫到使用者選的本機位置，不要選 Network transfer: Backup and restore，App 沒有網路功能）
  - 說明（可直接貼）：
    > The user can back up all recordings to a ZIP file, or restore them from one, at a location they choose via the system file picker. The user starts this explicitly from Settings. A dataSync foreground service with a cancellable progress notification runs only while that copy is in progress, so a large backup is not interrupted if the user leaves the app.
  - 影片：設定 → 「備份全部錄音（ZIP）」→ 選位置 → 顯示通知與進度 → 完成訊息。

**政府應用程式、金融功能、新聞、COVID-19**：皆為否。

---

## 5. 測試與上線

- 若你的 Play 開發者帳戶是 2023 年 11 月 13 日之後建立的**個人**帳戶：要先跑**封閉測試**，至少 12 位測試人員連續加入 14 天，才能申請正式版。內部測試不算。
- 建議順序：內部測試（自己裝來看，幾分鐘就能用）→ 封閉測試（12 人 × 14 天）→ 申請正式版。
- 目標 API：App 目前 targetSdk 37，符合 Play 的最新目標 API 規定。

---

## 6. 上架前檢查清單

- [ ] `keystore.properties` 與上傳金鑰已建立並備份
- [ ] `./gradlew :app:bundleRelease` 產出 AAB
- [ ] 隱私權政策已換掉 `CONTACT_EMAIL` 並放到公開網址
- [ ] 五個語系的名稱、簡短／完整說明、圖示、主題圖片、截圖已上傳
- [ ] 應用程式內容：廣告、存取權、內容分級、目標對象、資料安全性、健康聲明、前景服務聲明（含兩支影片）
- [ ] 先在自己手機實際錄一晚，確認偵測正常再送審
