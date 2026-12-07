import os, sys
ROOT = sys.argv[1]  # .../fastlane/metadata/android
L = {}
L["en-US"] = dict(
title="SnoreTrack: Snore Recorder",
short="Find out how much you snore. Record overnight, hear it, track your nights.",
full="""Do you snore? How loud, and how often? SnoreTrack listens while you sleep and shows you in the morning.

Put your phone on the bedside table, tap Start, and go to sleep. In the morning you get:

• Snore Score (0–100) – one number for the whole night, weighted by how loud you snored
• Night timeline – every minute of the night, coloured by snoring intensity (light, loud, epic)
• Snore samples – listen to what you actually sounded like. Tap the timeline to jump to that moment, sort by loudest, or play them all in a row
• Night statistics – time recorded, time snoring and percentage, minutes at each intensity
• History – every night in one list, so you can see whether a change helps

BUILT TO RUN ALL NIGHT
• Designed to use as little battery and memory as possible: the microphone is read in half-second blocks and analysed with a lightweight algorithm
• Only snoring is saved, not the whole night – each sample is about 0.3 MB
• Start delay to skip the time it takes to fall asleep, and auto stop in case you forget
• Adjustable detection sensitivity
• You can turn the screen off; recording continues in the background

SMART DETECTION
SnoreTrack looks for the steady rhythm of snoring breath after breath. Talking, music, a fan switching on or a single bang are filtered out. Loudness is measured relative to your room's background noise.

PRIVATE BY DESIGN
• Everything stays on your phone. The app has no internet permission, no account, no ads and no tracking
• Choose how long to keep snore samples and nights
• Back up your night records (scores and timelines) and restore them on a new phone
• Export and import your settings

Available in English, 繁體中文, 简体中文, 日本語 and 한국어.

SnoreTrack is not a medical device and does not diagnose sleep apnea or any other condition. If you have breathing pauses, gasping or daytime sleepiness, talk to a doctor.""")
L["zh-TW"] = dict(
title="SnoreTrack 打呼偵測與錄音",
short="你打呼有多嚴重？整晚錄音、回放聲音、追蹤每一晚的變化。",
full="""你會打呼嗎？有多大聲、多頻繁？SnoreTrack 在你睡覺時聆聽，早上告訴你答案。

把手機放在床頭櫃，按下開始，安心睡覺。早上你會看到：

• 打呼分數（0–100）——用一個數字代表整晚，依打呼音量加權
• 整晚時間軸——每一分鐘依打呼強度上色（輕度、大聲、非常大聲）
• 打呼片段——聽聽自己實際的聲音。點時間軸就跳到那一刻，可依最大聲排序，或全部連續播放
• 整晚統計——錄音時間、打呼時間與比例、各強度的分鐘數
• 歷史紀錄——每一晚列在一起，看看改變習慣有沒有效

整晚運作也省電
• 以最省電、最省記憶體為設計目標：每半秒讀取一次麥克風，用輕量演算法分析
• 只保存打呼片段，不保存整晚錄音，每段約 0.3 MB
• 延遲開始，略過入睡前的時間；自動停止，忘了關也沒關係
• 可調整偵測靈敏度
• 可以關掉螢幕，錄音會在背景繼續

聰明偵測
SnoreTrack 尋找一口氣接一口氣、規律的打呼節奏，過濾掉說話、音樂、電扇啟動或單次的碰撞聲。音量以房間的背景噪音為基準計算。

重視隱私
• 所有資料都只存在你的手機。App 沒有網路權限、不需要帳號、沒有廣告、不追蹤
• 可設定打呼片段與紀錄要保留多久
• 可備份每晚紀錄（分數與時間軸），換手機時還原
• 可匯出／匯入設定

支援 English、繁體中文、简体中文、日本語、한국어。

SnoreTrack 不是醫療器材，無法診斷睡眠呼吸中止症或任何疾病。若有呼吸暫停、喘不過氣或白天嗜睡，請諮詢醫師。""")
L["zh-CN"] = dict(
title="SnoreTrack 打鼾检测与录音",
short="你打鼾有多严重？整晚录音、回放声音、追踪每一晚的变化。",
full="""你会打鼾吗？有多大声、多频繁？SnoreTrack 在你睡觉时聆听，早上告诉你答案。

把手机放在床头柜，按下开始，安心睡觉。早上你会看到：

• 打鼾分数（0–100）——用一个数字代表整晚，按打鼾音量加权
• 整晚时间轴——每一分钟按打鼾强度上色（轻度、大声、非常大声）
• 打鼾片段——听听自己实际的声音。点时间轴即可跳到那一刻，可按最大声排序，或全部连续播放
• 整晚统计——录音时间、打鼾时间与比例、各强度的分钟数
• 历史记录——每一晚列在一起，看看改变习惯是否有效

整晚运行也省电
• 以最省电、最省内存为设计目标：每半秒读取一次麦克风，用轻量算法分析
• 只保存打鼾片段，不保存整晚录音，每段约 0.3 MB
• 延迟开始，略过入睡前的时间；自动停止，忘了关也没关系
• 可调整检测灵敏度
• 可以关闭屏幕，录音会在后台继续

智能检测
SnoreTrack 寻找一口气接一口气、有规律的打鼾节奏，过滤掉说话、音乐、风扇启动或单次的撞击声。音量以房间的背景噪音为基准计算。

重视隐私
• 所有数据都只存在你的手机。应用没有网络权限、无需账号、没有广告、不追踪
• 可设置打鼾片段与记录要保留多久
• 可备份每晚记录（分数与时间轴），换手机时还原
• 可导出／导入设置

支持 English、繁體中文、简体中文、日本語、한국어。

SnoreTrack 不是医疗器械，无法诊断睡眠呼吸暂停或任何疾病。如有呼吸暂停、憋醒或白天嗜睡，请咨询医生。""")
L["ja-JP"] = dict(
title="SnoreTrack いびき録音・検出",
short="自分のいびきはどれくらい？一晩録音して、聞いて、毎晩の変化を記録。",
full="""いびきをかいていますか？どれくらい大きく、どれくらいの頻度で？SnoreTrack が眠っている間に聞き取り、朝に結果をお見せします。

スマホを枕元に置いて「開始」をタップし、眠るだけ。朝には次の情報がわかります。

• いびきスコア（0〜100）――いびきの大きさで重み付けした、一晩をひとつの数字で
• 一晩のタイムライン――1分ごとにいびきの強さ（小・大・特大）で色分け
• いびきの音声――実際の自分の音を聞けます。タイムラインをタップしてその時刻へ、大きい順に並べ替え、まとめて連続再生も
• 一晩の統計――録音時間、いびき時間と割合、強さごとの分数
• 履歴――毎晩の記録を一覧で。習慣を変えた効果を確認できます

一晩中動かしても省電力
• 電池とメモリの消費をできるだけ抑える設計：マイクを0.5秒ごとに読み取り、軽量なアルゴリズムで分析
• 保存するのはいびきの部分だけで、一晩分は保存しません。1件あたり約0.3MB
• 開始の遅延で寝つくまでの時間をスキップ、止め忘れても自動停止
• 検出感度を調整可能
• 画面を消しても、録音はバックグラウンドで続きます

賢い検出
SnoreTrack は、ひと呼吸ごとに繰り返す規則的ないびきのリズムを探します。話し声、音楽、扇風機の作動音、単発の物音は除外します。音量は部屋の背景雑音を基準に測ります。

プライバシー重視
• データはすべてスマホの中だけ。インターネット権限なし、アカウント不要、広告なし、トラッキングなし
• いびき音声と記録の保存期間を設定可能
• 毎晩の記録（スコアとタイムライン）をバックアップし、新しいスマホで復元
• 設定のエクスポート／インポート

English、繁體中文、简体中文、日本語、한국어 に対応。

SnoreTrack は医療機器ではなく、睡眠時無呼吸症候群などの病気を診断するものではありません。呼吸の停止やあえぎ、日中の強い眠気がある場合は医師に相談してください。""")
L["ko-KR"] = dict(
title="SnoreTrack 코골이 녹음·감지",
short="내 코골이는 얼마나 심할까? 밤새 녹음하고, 들어 보고, 매일 밤 변화를 기록하세요.",
full="""코를 고시나요? 얼마나 크게, 얼마나 자주? SnoreTrack이 잠자는 동안 듣고 아침에 알려 드립니다.

휴대폰을 협탁에 두고 시작을 누른 뒤 잠드세요. 아침에 확인할 수 있는 내용:

• 코골이 점수(0–100) – 코골이 크기로 가중한, 밤 전체를 나타내는 하나의 숫자
• 밤 타임라인 – 매 분을 코골이 강도(약, 큼, 매우 큼)에 따라 색으로 표시
• 코골이 녹음 – 실제로 어떤 소리였는지 들어 보세요. 타임라인을 누르면 그 순간으로 이동하고, 큰 소리순 정렬이나 모두 이어서 재생도 가능
• 밤 통계 – 녹음 시간, 코골이 시간과 비율, 강도별 분
• 기록 – 모든 밤을 한 목록에서 보며 생활 습관 변화의 효과를 확인

밤새 켜 두어도 배터리 절약
• 배터리와 메모리 사용을 최소화하도록 설계: 마이크를 0.5초 단위로 읽고 가벼운 알고리즘으로 분석
• 밤 전체가 아니라 코골이 구간만 저장, 개당 약 0.3MB
• 시작 지연으로 잠들기까지의 시간을 건너뛰고, 잊어도 자동 정지
• 감지 민감도 조절
• 화면을 꺼도 백그라운드에서 녹음이 계속됩니다

똑똑한 감지
SnoreTrack은 숨 쉴 때마다 반복되는 규칙적인 코골이 리듬을 찾습니다. 말소리, 음악, 선풍기 켜지는 소리, 한 번의 쿵 소리는 걸러냅니다. 소리 크기는 방의 배경 소음을 기준으로 측정합니다.

개인정보 보호
• 모든 데이터는 휴대폰에만 저장됩니다. 인터넷 권한 없음, 계정 불필요, 광고 없음, 추적 없음
• 코골이 녹음과 기록의 보관 기간 설정
• 매일 밤 기록(점수와 타임라인)을 백업하고 새 휴대폰에서 복원
• 설정 내보내기/가져오기

English, 繁體中文, 简体中文, 日本語, 한국어 지원.

SnoreTrack은 의료기기가 아니며 수면무호흡증 등 어떤 질환도 진단하지 않습니다. 호흡 정지, 헐떡임, 낮 졸림이 있으면 의사와 상담하세요.""")
for loc, d in L.items():
    p = os.path.join(ROOT, loc); os.makedirs(p, exist_ok=True)
    assert len(d["title"]) <= 30, (loc, len(d["title"]))
    assert len(d["short"]) <= 80, (loc, len(d["short"]))
    assert len(d["full"]) <= 4000, (loc, len(d["full"]))
    open(os.path.join(p,"title.txt"),"w").write(d["title"])
    open(os.path.join(p,"short_description.txt"),"w").write(d["short"])
    open(os.path.join(p,"full_description.txt"),"w").write(d["full"])
    print(loc, len(d["title"]), len(d["short"]), len(d["full"]))
