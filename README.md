# SnoreTrack（打呼偵測與紀錄）

`tw.owenstudio.snoretrack` · Kotlin + Jetpack Compose · minSdk 26（Android 8.0）· targetSdk 37

參考 SnoreLab 的核心體驗：整晚放在床頭，早上看「打呼分數」、整晚時間軸，並回放打呼片段。
背景錄音以「最省電、最省記憶體」為第一優先設計。

## 功能

- **整晚偵測**：按「開始」後在背景持續偵測，可關螢幕。可設定延遲開始（略過入睡前時間）與自動停止（從按下開始起算，防止忘記關）。
- **只存打呼片段**：整晚只做輕量分析，確認打呼後才把前 1 秒到最後一聲後 6 秒寫成小檔（每段最長 20 秒、每段之間至少間隔 45 秒，讓整晚取樣平均）。每晚保留數有上限（20／40／80），超過時刪掉最小聲的。
- **打呼分數（0–100）**：每小時錄音中，打呼分鐘數依音量加權（輕度×1、大聲×2、非常大聲×3）。全晚都非常大聲＝100。不到 1 小時的錄音以 1 小時計，避免短錄音分數虛高。
- **單晚結果**：分數與等級、錄音時間、打呼時間與百分比、輕度／大聲／非常大聲各幾分鐘。
- **整晚時間軸**：每分鐘一條長條，顏色＝打呼等級，灰底＝環境音量；標出整點時刻。**點長條就播放最近的打呼片段**，正在播放的片段會在時間軸上反白。
- **片段回放**：依時間或最大聲排序、單段播放／暫停、進度條、「全部播放」依序連播。
- **歷史紀錄**：每晚一張卡片（日期、時段、時長、分數、打呼比例），可刪除。
- **保留期限**：打呼片段保留 7／30／90 天或永久（預設 30 天）；每晚紀錄保留 30／90／365 天或永久（預設永久）。過期自動刪除；在設定裡縮短期限、會立刻刪掉資料時，會先跳出確認。
- **介面語言**：English、繁中、簡中、日文、韓文，可在 App 內切換或跟隨系統。

> SnoreTrack 不是醫療器材，無法診斷睡眠呼吸中止症。

## 偵測演算法（`audio/SnoreDetector.kt`）

每 100 毫秒一個音框，全部是每個樣本幾次乘加，不配置記憶體：

1. 去直流 + 一階低通（約 1 kHz），算出總能量與低頻能量。
2. 自適應底噪：開頭 2 秒取最安靜的音框當底噪（忽略剛開麥克風時的數位靜音）；之後安靜時快速下修、有聲音時極慢上修；若是持續不斷的噪音（例如半夜開電扇），約 10 秒內跟上，偵測很快恢復。
3. 音框判定為「大聲」：高於底噪超過門檻（靈敏度 低 12／中 8／高 5 dB）且低頻佔 40% 以上（排除高頻嗶聲、碗盤聲）。
4. 大聲音框合併成事件（容許 200 毫秒空隙）。0.3–3.5 秒、而且音量起伏平順的才算候選（說話的音節會讓音量一跳一跳，被濾掉）；更長的（說話、音樂、電扇啟動）直接打斷節律。間隔不到 1.5 秒的第二聲視為同一口氣的後半段（吸氣＋吐氣都會打呼的人），合併成一次。
5. **呼吸節律確認**：連續 4 個候選，間隔 1.5–10 秒且都在平均間隔的 ±25% 內、長度彼此在 0.7–1.4 倍內，才確認為打呼，並回溯把前面幾個也算進去。之後每一聲都要符合這段打呼的平均間隔（或剛好 2 倍，代表中間有一口沒打呼）與長度；容許夾一個雜音，超過 10 秒沒聲音即結束這一段。
6. 每分鐘記錄最大等級（依高於底噪的峰值：<16 dB 輕度、<26 dB 大聲、以上非常大聲）與平均環境音量。

音量是「相對房間背景噪音」，不是絕對分貝，所以請比較同一地點錄的夜晚。
單元測試 `app/src/test/.../SnoreDetectorTest.kt`（14 項）用合成訊號驗證：規律打呼、兩段式打呼（含第一聲很長的）、慢呼吸夾漏一口、快呼吸都會被抓到；長時間連續聲音、高頻規律嗶聲、不規律單次聲音不會被算成打呼；模擬說話的誤判率上限；開頭數位靜音＋電扇、半夜開電扇後能恢復偵測；WAV 檔頭與 μ-law 編解碼正確。

## 五條規則如何落實

### 規則 1：Application ID
- `app/build.gradle.kts`：`namespace` 與 `applicationId` 都是 `tw.owenstudio.snoretrack`。
- 原始碼位於 `app/src/main/java/tw/owenstudio/snoretrack/`。

### 規則 2：多語
- 所有介面文字在 `res/values*/strings.xml`：`values`（English 預設）、`values-zh-rTW`、`values-zh-rCN`、`values-ja`、`values-ko`。各語系 key 與格式參數已用腳本比對一致，程式引用的 `R.string` 都存在。
- `res/resources.properties`（`unqualifiedResLocale=en`）＋ gradle `generateLocaleConfig = true`：Android 13+ 系統「App 語言」可切換。
- App 內語言選擇（設定 → 一般 → 語言，含「跟隨系統」）：`AppCore.kt` 的 `LocaleHelper`。API 33+ 用 `LocaleManager.applicationLocales`；API 32 以下在 `MainActivity`／兩個 Service 的 `attachBaseContext` 用 `createConfigurationContext` 包裝。沒有引入 AppCompat。
- `bundle { language { enableSplit = false } }`：上架 AAB 時所有語言都在主 APK 內，App 內切換才不會缺語言。

### 規則 3：最節省記憶體及電池
- **依賴只有三個**：activity-compose、lifecycle-runtime-compose、Compose UI／Material3。沒有 Play Services、分析、廣告、WorkManager、資料庫函式庫（資料用 `org.json`）。release APK 約 1.1 MB（只保留五種語言的資源）。
- release 開啟 `isMinifyEnabled` 與 `isShrinkResources`。沒有 NDK。
- **背景錄音**（`audio/RecorderService.kt`）：
  - 前景服務只在錄音期間存在，結束即 `stopSelf()`，回傳 `START_NOT_STICKY`，通知頻道 `IMPORTANCE_LOW`。
  - **不使用 WakeLock、不用鬧鐘、不做輪詢**。錄音中的 AudioRecord 本身就會持續送資料。
  - 16 kHz 單聲道；AudioRecord 內部緩衝 2 秒，執行緒每次阻塞讀 0.5 秒資料 → **每秒只醒來 2 次**。
  - 優先用 `UNPROCESSED` 音源（沒有自動增益，音量可比較，也省掉系統的降噪運算），不支援時改用 `VOICE_RECOGNITION`。
  - 整晚記憶體固定：一個 0.5 秒讀取緩衝、40 秒 μ-law 環形緩衝（640 KB，比 PCM16 省一半，足以涵蓋確認打呼所需的 4 口氣）、1 秒寫檔緩衝；每分鐘資料每晚約 1 KB。音框處理零配置。
  - 片段存成 8-bit μ-law WAV（16 KB/秒，每段約 0.3 MB），不需要編碼器、幾乎不耗 CPU。
  - 通知用系統計時器（chronometer）顯示經過時間，**整晚只更新一次通知**（延遲結束、開始偵測時）。
  - 每 3 分鐘、以及每存好一段片段時，把進度原子寫入 JSON（只有幾 KB），防止意外中斷時資料遺失。
  - 若 App 半夜被系統殺掉，下次打開「紀錄」時會自動清理：刪掉沒列進紀錄的片段（例如被殺時正在寫的那段）、移除檔案已不存在的項目、刪掉沒有紀錄檔的片段資料夾。
- **介面**：即時音量與計時只在畫面可見時收集（`collectAsStateWithLifecycle`，`rememberTicker` 在 onStop 停止）。時間軸是單一 Canvas，只在資料改變時重畫；文字 Paint 重複使用。MediaPlayer 同時最多一個，畫面離開（onStop）或返回時立即釋放。
- `Application.onCreate` 沒有任何預載；單一程序。
- 延遲開始的做法：麥克風一開始就打開但不分析，用「讀到的樣本數」計時。這樣不需要鬧鐘或 WakeLock，也不會因為手機深度休眠讓延遲變得不準（Android 14+ 也不允許背景再啟動麥克風）。

### 規則 4：可以完全關閉
- 入口：設定頁底部「完全關閉 App」；錄音通知上也有「停止並結束」。
- 流程（`AppCore.kt` 的 `AppExit`）：若正在錄音，先讓錄音服務**存檔**再繼續（最多等 8 秒保底）→ 停止所有服務、移除通知 → 透過 SharedFlow 讓所有 Activity `finishAndRemoveTask()` → 400 毫秒後 `Process.killProcess(myPid())`。
- **開機廣播：不需要**。這是「使用者打開才做事」的 App，沒有小工具、排程或鬧鐘，所以沒有註冊 `RECEIVE_BOOT_COMPLETED`，也沒有任何 Job／鬧鐘。完全關閉後不會自行重啟。

### 規則 5：設定檔可備份
- 設定在 `shared_prefs/settings.xml`（`data/Settings.kt`）。
- Auto Backup：`android:allowBackup="true"`；`res/xml/data_extraction_rules.xml`（Android 12+，cloud-backup 與 device-transfer）與 `res/xml/backup_rules.xml`（舊版）包含 settings.xml、`files/config/` 與每晚紀錄 `files/sessions/`，不包含錄音 `files/clips/`。
- 手動匯出／匯入設定（設定 → 資料與備份）：SAF `CreateDocument`／`OpenDocument`，不需儲存權限。JSON 含 `format`、`version`、`appId`、`appVersion`；匯入時驗證格式、版本與 appId，限制 64 KB，有的欄位才覆蓋（合併），匯入後立即套用語言。（`backup/SettingsIO.kt`）
- **紀錄備份／還原**（`backup/RecordsIO.kt`）：只備份每晚的紀錄（分數、時間軸、統計），**不含打呼錄音**。
  - 一個 JSON 檔（`format`／`version`／`appId`／`appVersion` + 每晚資料），每晚只有幾 KB，所以直接在設定頁完成，不需要前景服務。
  - 還原時先驗證整份檔案再寫入；同一晚已存在（同 id、同開始時間）就略過，不會重複；不同的夜晚撞到同 id 就新增一份，不覆蓋；寫入失敗會刪掉這次新增的資料。限制 8 MB。
  - 從 1.0.0 升級、已有紀錄的使用者，片段保留期限預設為「永久」，不會在沒詢問的情況下刪掉舊錄音；新安裝預設 30 天。匯入的設定若會刪資料，同樣先跳確認。
  - 每晚紀錄也加入 Android 自動備份（`files/sessions/`），換手機登入同一 Google 帳號會自動回來；錄音資料夾 `files/clips/` 不備份。
  - 還原回來的夜晚沒有音檔，單晚畫面會說明「打呼片段已不再保留」。
- **例外說明（規則 5）**：打呼錄音刻意不提供備份。錄音體積大（每晚最多約 12 MB），而且有保留期限；要備份就得用 dataSync 前景服務，Play 上架還要多一份權限聲明。依 Owen 決定（2026-12-07）只備份紀錄。設定頁的說明文字也寫明備份不含錄音。

## 建置

需要 JDK 17+、Android SDK（platform 37.2）。

```bash
./gradlew :app:assembleRelease        # 產出 app/build/outputs/apk/release/app-release.apk
./gradlew :app:testDebugUnitTest      # 偵測演算法單元測試
```

沒有 `keystore.properties` 時，release 用 debug 金鑰簽章，方便直接安裝測試；上架用的上傳金鑰設定方式見 `store/PLAY_CONSOLE_GUIDE.md`。

## 上架 Google Play

- 商店素材（五種語言的名稱、說明、圖示、主題圖片、截圖）：`fastlane/metadata/android/`
- 隱私權政策：`docs/privacy-policy.html`（上架前要換掉 `CONTACT_EMAIL` 並放到公開網址）
- 完整步驟、各項聲明的建議答案、前景服務聲明文字：`store/PLAY_CONSOLE_GUIDE.md`
- 截圖是用 Robolectric 執行 App 實際的 Compose 畫面產生：`./gradlew :app:testDebugUnitTest --tests '*StoreScreenshots*' -Pscreenshots=true`
也可以把專案推到 GitHub，用 `.github/workflows/build.yml` 自動建置並下載 APK。

## 已知限制

- **尚未實機測試**：已在雲端環境完成 release 編譯、Android lint 與單元測試（合成訊號），但還沒在真實手機上錄過一整晚。偵測門檻可能需要依實機結果微調（設定中的靈敏度就是為此保留）。
- 音量是相對值，不同手機、不同擺放位置之間的分數不能直接比較。
- 有規律節奏的說話或電視聲仍可能被誤判：用刻意做成接近呼吸節奏的模擬說話測試，誤判率約 10%（修正前是 99%）。實際睡覺環境通常好得多，但開著電視睡的人請留意。
- 確認打呼需要 4 口氣，所以一段打呼的第一次會在大約 15–40 秒後才出現在畫面上（之後會回溯補上，紀錄不會少）。
- 分數公式是自訂的，與 SnoreLab 的專有分數數值不同，只有趨勢意義相近。
- 部分廠牌（小米、華為、OPPO 等）的省電機制可能強制停止背景錄音；若錄音提早中斷，請把本 App 的電池用量設為「不受限制」。
- 通話或其他 App 佔用麥克風時，Android 會讓本 App 收到靜音，該時段不會偵測到打呼。
- 第一版不含：生活因素／對策紀錄、多晚趨勢圖、分享音檔、呼吸中止分析（BreathFlow 類功能）。
