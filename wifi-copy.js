(function (root) {
  "use strict";

  const copy = {
    en: {
      connection: "Wi-Fi connection", disconnectedCopy: "No Android phone is paired with this PWA.", pairingUnavailable: "Secure Wi-Fi pairing is available. This milestone establishes the encrypted direct link only; phone data sync is not included.", liveUnavailable: "Only the authenticated Wi-Fi link status is live. Android contacts, messages and call history are not synced in this milestone.", pairingLimit: "Wi-Fi: direct WebRTC pairing uses a one-time QR exchange and an authenticated encrypted data channel. No STUN, TURN, HTTP or relay server is used. Phone-data sync is not included.", privacyCopy: "The phones connect directly over the shared Wi-Fi network. Pairing uses P-256 keys, an authenticated handshake and AES-GCM packets. Private browser keys are non-extractable CryptoKeys in IndexedDB, not an iOS Keychain vault; this milestone does not sync phone content.",
      wifiTitle: "Secure Wi-Fi", wifiDescription: "Connect directly to the Android phone on the same Wi-Fi. Signaling is exchanged by QR; no server or network relay is used.", wifiDisconnected: "Not connected", wifiReady: "Ready to pair", wifiScanning: "Scan the Android one-time QR", wifiCreatingOffer: "Creating a direct encrypted link…", wifiOfferReady: "Show this QR to Android to continue", wifiAwaitingAnswer: "Scan the answer QR shown on Android", wifiAuthenticating: "Authenticating both phones…", wifiConnected: "Secure Wi-Fi connection authenticated", wifiError: "Connection could not be established", wifiPair: "Pair / reconnect", wifiDisconnect: "Disconnect", wifiForget: "Forget this Android", wifiForgetConfirm: "Remove this Android pairing from this browser? If the phone is offline, also choose Forget on Android to revoke its saved trust.", wifiConfirmDevice: "Connect directly to {device}? Only continue if this is your Android phone and both phones are on the same trusted Wi-Fi.", wifiScanTitle: "Scan Android pairing QR", wifiScanHelp: "Open the Wi-Fi pairing card on Android and scan its fresh one-time QR code.", wifiOfferTitle: "Offer QR for Android", wifiOfferHelp: "Keep this screen open and scan this QR with the Android companion. Then scan the answer QR Android displays.", wifiScanAnswer: "Scan Android answer QR", wifiAnswerTitle: "Scan Android answer", wifiAnswerHelp: "Point the camera at the answer QR shown by the Android companion.", wifiCancel: "Cancel", wifiCameraDenied: "Camera access is required to scan pairing QR codes.", wifiUnsupported: "Use current iPhone Safari over HTTPS with camera access and WebRTC support.", wifiCancelled: "Pairing was cancelled.", wifiRemoteRevoked: "The Android pairing was revoked.", wifiLocalForgotten: "Pairing removed from this browser. If Android was offline, forget it there too.", wifiSameNetwork: "Both phones must use the same Wi-Fi network; guest/client isolation may block direct connections.", wifiPairedDevice: "Paired Android: {device}", wifiNeedsAndroid: "Start pairing on Android first, then scan its one-time QR here.", wifiExpired: "That one-time QR expired. Create a fresh QR on Android and try again.", wifiWaiting: "Waiting for Android to scan the offer…", wifiWrongCode: "This QR is not a valid PhoneBridge Wi-Fi pairing code.", wifiConsent: "Pairing requires an explicit approval on Android for a new iPhone identity.", wifiStatusConnected: "Authenticated direct link only — no phone data is synced in this milestone."
    },
    fa: {
      connection: "اتصال Wi‑Fi", disconnectedCopy: "هنوز گوشی اندرویدی به این PWA جفت نشده است.", pairingUnavailable: "اتصال امن Wi‑Fi در دسترس است. این مرحله فقط پیوند مستقیم رمزگذاری‌شده را برقرار می‌کند و همگام‌سازی دادهٔ گوشی را شامل نمی‌شود.", liveUnavailable: "فقط وضعیت پیوند احراز هویت‌شدهٔ Wi‑Fi زنده است؛ مخاطبان، پیام‌ها و سابقهٔ تماس Android در این مرحله همگام نمی‌شوند.", pairingLimit: "Wi‑Fi: جفت‌سازی WebRTC مستقیم با QR یک‌بارمصرف و کانال دادهٔ رمزگذاری‌شدهٔ احراز هویت‌شده انجام می‌شود. از STUN، TURN، HTTP یا سرور واسطه استفاده نمی‌شود. همگام‌سازی دادهٔ گوشی جزو این مرحله نیست.", privacyCopy: "گوشی‌ها مستقیماً از طریق Wi‑Fi مشترک متصل می‌شوند. جفت‌سازی از کلیدهای P‑256، دست‌دهی احراز هویت‌شده و بسته‌های AES‑GCM استفاده می‌کند. کلیدهای خصوصی مرورگر به‌شکل CryptoKey غیرقابل‌استخراج در IndexedDB هستند، نه خزانهٔ Keychain آیفون؛ محتوای گوشی در این مرحله همگام نمی‌شود.",
      wifiTitle: "اتصال امن Wi‑Fi", wifiDescription: "مستقیماً و روی Wi‑Fi مشترک به گوشی Android وصل شوید. پیام‌های signaling با QR ردوبدل می‌شوند و سرور یا relay شبکه‌ای وجود ندارد.", wifiDisconnected: "متصل نیست", wifiReady: "آمادهٔ اتصال", wifiScanning: "QR یک‌بارمصرف Android را اسکن کنید", wifiCreatingOffer: "در حال ساخت پیوند مستقیم رمزگذاری‌شده…", wifiOfferReady: "برای ادامه این QR را با Android اسکن کنید", wifiAwaitingAnswer: "QR پاسخ نمایش‌داده‌شده در Android را اسکن کنید", wifiAuthenticating: "در حال احراز هویت هر دو گوشی…", wifiConnected: "اتصال امن Wi‑Fi احراز هویت شد", wifiError: "برقراری اتصال ممکن نشد", wifiPair: "اتصال / اتصال دوباره", wifiDisconnect: "قطع اتصال", wifiForget: "فراموش‌کردن Android", wifiForgetConfirm: "این جفت‌سازی Android از این مرورگر حذف شود؟ اگر گوشی آفلاین است، برای لغو اعتماد ذخیره‌شده در Android، آنجا هم «فراموش‌کردن» را بزنید.", wifiConfirmDevice: "به‌طور مستقیم به {device} وصل شوید؟ فقط اگر این گوشی Android شماست و هر دو گوشی به Wi‑Fi مطمئن مشترک وصل‌اند ادامه دهید.", wifiScanTitle: "اسکن QR اتصال Android", wifiScanHelp: "کارت جفت‌سازی Wi‑Fi را در Android باز کنید و QR تازه و یک‌بارمصرف آن را اسکن کنید.", wifiOfferTitle: "QR پیشنهاد برای Android", wifiOfferHelp: "این صفحه را باز نگه دارید و QR را با برنامهٔ همراه Android اسکن کنید. سپس QR پاسخ نمایش‌داده‌شده در Android را اسکن کنید.", wifiScanAnswer: "اسکن QR پاسخ Android", wifiAnswerTitle: "اسکن پاسخ Android", wifiAnswerHelp: "دوربین را به‌سمت QR پاسخ در برنامهٔ همراه Android بگیرید.", wifiCancel: "لغو", wifiCameraDenied: "برای اسکن کدهای QR اتصال به دسترسی دوربین نیاز است.", wifiUnsupported: "از Safari به‌روز آیفون با HTTPS، دسترسی دوربین و پشتیبانی WebRTC استفاده کنید.", wifiCancelled: "اتصال لغو شد.", wifiRemoteRevoked: "جفت‌سازی Android لغو شد.", wifiLocalForgotten: "جفت‌سازی از این مرورگر حذف شد. اگر Android آفلاین بود، آنجا هم فراموشش کنید.", wifiSameNetwork: "هر دو گوشی باید در یک شبکهٔ Wi‑Fi باشند؛ جداسازی دستگاه‌های مهمان ممکن است اتصال مستقیم را مسدود کند.", wifiPairedDevice: "Android جفت‌شده: {device}", wifiNeedsAndroid: "ابتدا در Android اتصال را شروع کنید و سپس QR یک‌بارمصرف آن را اینجا اسکن کنید.", wifiExpired: "QR یک‌بارمصرف منقضی شده است. در Android QR تازه‌ای بسازید و دوباره تلاش کنید.", wifiWaiting: "در انتظار اسکن پیشنهاد در Android…", wifiWrongCode: "این QR کد جفت‌سازی Wi‑Fi معتبر PhoneBridge نیست.", wifiConsent: "برای هویت تازهٔ آیفون، تأیید صریح در Android لازم است.", wifiStatusConnected: "فقط پیوند مستقیم احراز هویت‌شده؛ در این مرحله دادهٔ گوشی همگام نمی‌شود."
    },
    ar: {
      connection: "اتصال Wi-Fi", disconnectedCopy: "لم يتم إقران هاتف Android بهذا التطبيق بعد.", pairingUnavailable: "إقران Wi-Fi الآمن متاح. تقتصر هذه المرحلة على إنشاء رابط مباشر مشفر؛ مزامنة بيانات الهاتف غير مشمولة.", liveUnavailable: "حالة رابط Wi-Fi الموثق فقط هي المباشرة؛ لا تتم مزامنة جهات اتصال Android أو رسائله أو سجل مكالماته في هذه المرحلة.", pairingLimit: "Wi-Fi: يستخدم الإقران المباشر عبر WebRTC تبادل QR لمرة واحدة وقناة بيانات مشفرة موثقة. لا يُستخدم STUN أو TURN أو HTTP أو خادم ترحيل. مزامنة بيانات الهاتف غير مشمولة.", privacyCopy: "يتصل الهاتفان مباشرة عبر شبكة Wi-Fi مشتركة. يستخدم الإقران مفاتيح P-256 ومصافحة موثقة وحزم AES-GCM. مفاتيح المتصفح الخاصة غير قابلة للاستخراج ومحفوظة في IndexedDB، وليست خزنة iOS Keychain؛ لا تتم مزامنة محتوى الهاتف في هذه المرحلة.",
      wifiTitle: "اتصال Wi-Fi آمن", wifiDescription: "اتصل مباشرة بهاتف Android على شبكة Wi-Fi نفسها. يتم تبادل الإشارات عبر QR دون خادم أو مرحّل شبكي.", wifiDisconnected: "غير متصل", wifiReady: "جاهز للإقران", wifiScanning: "امسح QR Android لمرة واحدة", wifiCreatingOffer: "جارٍ إنشاء رابط مباشر مشفر…", wifiOfferReady: "اعرض QR هذا على Android للمتابعة", wifiAwaitingAnswer: "امسح QR الإجابة الظاهر على Android", wifiAuthenticating: "جارٍ التحقق من الهاتفين…", wifiConnected: "تم توثيق اتصال Wi-Fi الآمن", wifiError: "تعذر إنشاء الاتصال", wifiPair: "إقران / إعادة الاتصال", wifiDisconnect: "قطع الاتصال", wifiForget: "نسيان Android هذا", wifiForgetConfirm: "إزالة إقران Android من هذا المتصفح؟ إذا كان الهاتف غير متصل، اختر نسيان على Android أيضًا لإلغاء الثقة المحفوظة.", wifiConfirmDevice: "هل تريد الاتصال مباشرة بـ {device}؟ تابع فقط إذا كان هذا هاتف Android الخاص بك وكان الهاتفان على شبكة Wi-Fi موثوقة واحدة.", wifiScanTitle: "امسح QR إقران Android", wifiScanHelp: "افتح بطاقة إقران Wi-Fi على Android وامسح رمز QR الجديد لمرة واحدة.", wifiOfferTitle: "QR العرض إلى Android", wifiOfferHelp: "أبق هذه الشاشة مفتوحة وامسح QR بتطبيق Android، ثم امسح QR الإجابة الذي يعرضه Android.", wifiScanAnswer: "امسح QR إجابة Android", wifiAnswerTitle: "امسح إجابة Android", wifiAnswerHelp: "وجّه الكاميرا إلى QR الإجابة الذي يعرضه تطبيق Android.", wifiCancel: "إلغاء", wifiCameraDenied: "يلزم السماح بالكاميرا لمسح رموز QR للإقران.", wifiUnsupported: "استخدم Safari حديثًا على iPhone عبر HTTPS مع الكاميرا وWebRTC.", wifiCancelled: "تم إلغاء الإقران.", wifiRemoteRevoked: "تم إلغاء إقران Android.", wifiLocalForgotten: "أزيل الإقران من هذا المتصفح. إذا كان Android غير متصل، فانسَه هناك أيضًا.", wifiSameNetwork: "يجب أن يكون الهاتفان على شبكة Wi-Fi نفسها؛ قد يمنع عزل الأجهزة اتصالًا مباشرًا.", wifiPairedDevice: "Android المقترن: {device}", wifiNeedsAndroid: "ابدأ الإقران على Android أولًا، ثم امسح QR لمرة واحدة هنا.", wifiExpired: "انتهت صلاحية QR لمرة واحدة. أنشئ رمزًا جديدًا على Android وحاول مجددًا.", wifiWaiting: "بانتظار مسح Android للعرض…", wifiWrongCode: "هذا ليس رمز إقران Wi-Fi صالحًا من PhoneBridge.", wifiConsent: "يلزم تأكيد صريح على Android لهوية iPhone جديدة.", wifiStatusConnected: "رابط مباشر موثق فقط — لا تتم مزامنة بيانات الهاتف في هذه المرحلة."
    },
    id: {
      connection: "Koneksi Wi-Fi", disconnectedCopy: "Belum ada ponsel Android yang dipasangkan dengan PWA ini.", pairingUnavailable: "Penyandingan Wi-Fi aman tersedia. Tahap ini hanya membuat tautan langsung terenkripsi; sinkronisasi data ponsel tidak termasuk.", liveUnavailable: "Hanya status tautan Wi-Fi terautentikasi yang aktif; kontak, pesan, dan riwayat panggilan Android tidak disinkronkan pada tahap ini.", pairingLimit: "Wi-Fi: pairing WebRTC langsung memakai pertukaran QR sekali pakai dan kanal data terenkripsi terautentikasi. Tidak menggunakan STUN, TURN, HTTP, atau server relay. Sinkronisasi data ponsel tidak termasuk.", privacyCopy: "Kedua ponsel terhubung langsung melalui Wi-Fi yang sama. Pairing memakai kunci P-256, handshake terautentikasi, dan paket AES-GCM. Kunci privat browser adalah CryptoKey non-ekstraktabel di IndexedDB, bukan brankas iOS Keychain; konten ponsel tidak disinkronkan pada tahap ini.",
      wifiTitle: "Wi-Fi aman", wifiDescription: "Hubungkan langsung ke ponsel Android pada Wi-Fi yang sama. Signaling ditukar melalui QR; tidak ada server atau relay jaringan.", wifiDisconnected: "Tidak terhubung", wifiReady: "Siap dipasangkan", wifiScanning: "Pindai QR sekali pakai Android", wifiCreatingOffer: "Membuat tautan langsung terenkripsi…", wifiOfferReady: "Tampilkan QR ini ke Android untuk melanjutkan", wifiAwaitingAnswer: "Pindai QR jawaban yang ditampilkan Android", wifiAuthenticating: "Mengautentikasi kedua ponsel…", wifiConnected: "Koneksi Wi-Fi aman terautentikasi", wifiError: "Koneksi tidak dapat dibuat", wifiPair: "Pasangkan / sambungkan ulang", wifiDisconnect: "Putuskan", wifiForget: "Lupakan Android ini", wifiForgetConfirm: "Hapus pairing Android ini dari browser? Jika ponsel offline, pilih Lupakan di Android juga untuk mencabut kepercayaan tersimpan.", wifiConfirmDevice: "Hubungkan langsung ke {device}? Lanjutkan hanya jika ini ponsel Android Anda dan keduanya berada di Wi-Fi tepercaya yang sama.", wifiScanTitle: "Pindai QR pairing Android", wifiScanHelp: "Buka kartu pairing Wi-Fi di Android lalu pindai QR sekali pakai yang baru.", wifiOfferTitle: "QR penawaran untuk Android", wifiOfferHelp: "Biarkan layar ini terbuka dan pindai QR dengan aplikasi Android. Lalu pindai QR jawaban yang ditampilkan Android.", wifiScanAnswer: "Pindai QR jawaban Android", wifiAnswerTitle: "Pindai jawaban Android", wifiAnswerHelp: "Arahkan kamera ke QR jawaban yang ditampilkan aplikasi Android.", wifiCancel: "Batal", wifiCameraDenied: "Akses kamera diperlukan untuk memindai QR pairing.", wifiUnsupported: "Gunakan Safari iPhone terbaru melalui HTTPS dengan akses kamera dan dukungan WebRTC.", wifiCancelled: "Pairing dibatalkan.", wifiRemoteRevoked: "Pairing Android dicabut.", wifiLocalForgotten: "Pairing dihapus dari browser ini. Jika Android offline, lupakan juga di sana.", wifiSameNetwork: "Kedua ponsel harus memakai Wi-Fi yang sama; isolasi klien dapat memblokir koneksi langsung.", wifiPairedDevice: "Android dipasangkan: {device}", wifiNeedsAndroid: "Mulai pairing di Android terlebih dahulu, lalu pindai QR sekali pakai di sini.", wifiExpired: "QR sekali pakai kedaluwarsa. Buat QR baru di Android lalu coba lagi.", wifiWaiting: "Menunggu Android memindai penawaran…", wifiWrongCode: "QR ini bukan kode pairing Wi-Fi PhoneBridge yang valid.", wifiConsent: "Identitas iPhone baru harus disetujui langsung di Android.", wifiStatusConnected: "Hanya tautan langsung terautentikasi — data ponsel tidak disinkronkan pada tahap ini."
    },
    "zh-Hans": {
      connection: "Wi-Fi 连接", disconnectedCopy: "此 PWA 尚未与 Android 手机配对。", pairingUnavailable: "安全 Wi-Fi 配对现已可用。本阶段仅建立加密直连，不包含手机数据同步。", liveUnavailable: "只有经过身份验证的 Wi-Fi 链接状态是实时的；本阶段不会同步 Android 联系人、短信或通话记录。", pairingLimit: "Wi-Fi：直接 WebRTC 配对使用一次性 QR 交换和经过身份验证的加密数据通道。不使用 STUN、TURN、HTTP 或中继服务器。本阶段不包含手机数据同步。", privacyCopy: "两部手机通过同一 Wi-Fi 网络直接连接。配对使用 P-256 密钥、身份验证握手和 AES-GCM 数据包。浏览器私钥以不可导出的 CryptoKey 存储在 IndexedDB 中，并非 iOS Keychain 保险库；本阶段不会同步手机内容。",
      wifiTitle: "安全 Wi-Fi", wifiDescription: "在同一 Wi-Fi 网络上直接连接 Android 手机。信令通过 QR 交换；不使用服务器或网络中继。", wifiDisconnected: "未连接", wifiReady: "可以配对", wifiScanning: "扫描 Android 一次性 QR", wifiCreatingOffer: "正在创建加密直连…", wifiOfferReady: "将此 QR 显示给 Android 以继续", wifiAwaitingAnswer: "扫描 Android 显示的应答 QR", wifiAuthenticating: "正在验证两部手机…", wifiConnected: "安全 Wi-Fi 连接已通过验证", wifiError: "无法建立连接", wifiPair: "配对 / 重新连接", wifiDisconnect: "断开连接", wifiForget: "忘记此 Android", wifiForgetConfirm: "从此浏览器移除此 Android 配对？如果手机离线，也请在 Android 上选择“忘记”以撤销已保存的信任。", wifiConfirmDevice: "要直接连接到 {device} 吗？仅当这是您的 Android 手机且两部手机位于可信的同一 Wi-Fi 网络时继续。", wifiScanTitle: "扫描 Android 配对 QR", wifiScanHelp: "在 Android 上打开 Wi-Fi 配对卡，然后扫描新的单次 QR。", wifiOfferTitle: "发送给 Android 的 offer QR", wifiOfferHelp: "保持此屏幕打开，并使用 Android Companion 扫描 QR，然后扫描 Android 显示的 answer QR。", wifiScanAnswer: "扫描 Android answer QR", wifiAnswerTitle: "扫描 Android answer", wifiAnswerHelp: "将摄像头对准 Android Companion 显示的 answer QR。", wifiCancel: "取消", wifiCameraDenied: "扫描配对 QR 需要摄像头权限。", wifiUnsupported: "请在支持摄像头和 WebRTC 的新版 iPhone Safari HTTPS 页面中使用。", wifiCancelled: "配对已取消。", wifiRemoteRevoked: "Android 配对已撤销。", wifiLocalForgotten: "已从此浏览器移除配对。如果 Android 离线，也请在该设备上忘记此配对。", wifiSameNetwork: "两部手机必须使用同一 Wi-Fi；访客隔离可能会阻止直接连接。", wifiPairedDevice: "已配对 Android：{device}", wifiNeedsAndroid: "先在 Android 上开始配对，然后在此扫描其一次性 QR。", wifiExpired: "一次性 QR 已过期。请在 Android 上创建新的 QR 并重试。", wifiWaiting: "等待 Android 扫描 offer…", wifiWrongCode: "此 QR 不是有效的 PhoneBridge Wi-Fi 配对码。", wifiConsent: "新的 iPhone 身份需要在 Android 上明确批准。", wifiStatusConnected: "仅有经过验证的直连；本阶段不会同步手机数据。"
    },
    tr: {
      connection: "Wi-Fi bağlantısı", disconnectedCopy: "Bu PWA henüz bir Android telefonla eşleştirilmedi.", pairingUnavailable: "Güvenli Wi-Fi eşleştirmesi kullanılabilir. Bu aşama yalnızca şifreli doğrudan bağlantıyı kurar; telefon verilerinin eşitlenmesi kapsam dışıdır.", liveUnavailable: "Yalnızca kimliği doğrulanmış Wi-Fi bağlantı durumu canlıdır; bu aşamada Android kişileri, mesajları ve arama geçmişi eşitlenmez.", pairingLimit: "Wi-Fi: doğrudan WebRTC eşleştirmesi tek kullanımlık QR alışverişi ve kimliği doğrulanmış şifreli veri kanalı kullanır. STUN, TURN, HTTP veya relay sunucusu kullanılmaz. Telefon verisi eşitlemesi bu aşamaya dahil değildir.", privacyCopy: "Telefonlar aynı Wi-Fi ağı üzerinden doğrudan bağlanır. Eşleştirme P-256 anahtarları, kimliği doğrulanmış el sıkışması ve AES-GCM paketleri kullanır. Tarayıcı özel anahtarları IndexedDB’de dışa aktarılamayan CryptoKey olarak saklanır; iOS Keychain kasası değildir. Bu aşamada telefon içeriği eşitlenmez.",
      wifiTitle: "Güvenli Wi-Fi", wifiDescription: "Aynı Wi-Fi üzerindeki Android telefona doğrudan bağlanın. Sinyalleşme QR ile aktarılır; sunucu veya ağ relay’i kullanılmaz.", wifiDisconnected: "Bağlı değil", wifiReady: "Eşleştirmeye hazır", wifiScanning: "Android’in tek kullanımlık QR kodunu tarayın", wifiCreatingOffer: "Şifreli doğrudan bağlantı oluşturuluyor…", wifiOfferReady: "Devam etmek için bu QR’ı Android’e gösterin", wifiAwaitingAnswer: "Android’de gösterilen yanıt QR’ını tarayın", wifiAuthenticating: "İki telefon doğrulanıyor…", wifiConnected: "Güvenli Wi-Fi bağlantısı doğrulandı", wifiError: "Bağlantı kurulamadı", wifiPair: "Eşleştir / yeniden bağlan", wifiDisconnect: "Bağlantıyı kes", wifiForget: "Bu Android’i unut", wifiForgetConfirm: "Bu Android eşleştirmesi bu tarayıcıdan kaldırılsın mı? Telefon çevrimdışıysa kayıtlı güveni iptal etmek için Android’de de Unut’u seçin.", wifiConfirmDevice: "{device} cihazına doğrudan bağlanılsın mı? Yalnızca bu sizin Android telefonunuzsa ve iki telefon da aynı güvenilir Wi-Fi üzerindeyse devam edin.", wifiScanTitle: "Android eşleştirme QR’ını tarayın", wifiScanHelp: "Android’de Wi-Fi eşleştirme kartını açın ve yeni tek kullanımlık QR kodunu tarayın.", wifiOfferTitle: "Android için teklif QR’ı", wifiOfferHelp: "Bu ekranı açık tutun ve QR’ı Android Companion ile tarayın. Ardından Android’in gösterdiği yanıt QR’ını tarayın.", wifiScanAnswer: "Android yanıt QR’ını tarayın", wifiAnswerTitle: "Android yanıtını tarayın", wifiAnswerHelp: "Kamerayı Android Companion’da gösterilen yanıt QR’ına tutun.", wifiCancel: "İptal", wifiCameraDenied: "Eşleştirme QR kodlarını taramak için kamera izni gerekir.", wifiUnsupported: "Kamera ve WebRTC destekli güncel iPhone Safari’yi HTTPS üzerinden kullanın.", wifiCancelled: "Eşleştirme iptal edildi.", wifiRemoteRevoked: "Android eşleştirmesi iptal edildi.", wifiLocalForgotten: "Eşleştirme bu tarayıcıdan kaldırıldı. Android çevrimdışıysa orada da unutun.", wifiSameNetwork: "İki telefon aynı Wi-Fi ağında olmalı; istemci yalıtımı doğrudan bağlantıyı engelleyebilir.", wifiPairedDevice: "Eşleştirilmiş Android: {device}", wifiNeedsAndroid: "Önce Android’de eşleştirmeyi başlatın, ardından tek kullanımlık QR’ı burada tarayın.", wifiExpired: "Tek kullanımlık QR’ın süresi doldu. Android’de yeni bir QR oluşturup tekrar deneyin.", wifiWaiting: "Android’in teklifi taraması bekleniyor…", wifiWrongCode: "Bu QR geçerli bir PhoneBridge Wi-Fi eşleştirme kodu değil.", wifiConsent: "Yeni iPhone kimliği Android’de açıkça onaylanmalıdır.", wifiStatusConnected: "Yalnızca doğrulanmış doğrudan bağlantı — bu aşamada telefon verisi eşitlenmez."
    },
    ur: {
      connection: "Wi‑Fi کنکشن", disconnectedCopy: "یہ PWA ابھی Android فون کے ساتھ جوڑی نہیں گئی۔", pairingUnavailable: "محفوظ Wi‑Fi pairing دستیاب ہے۔ اس مرحلے میں صرف براہِ راست خفیہ رابطہ قائم ہوتا ہے؛ فون ڈیٹا کی ہم آہنگی شامل نہیں۔", liveUnavailable: "صرف تصدیق شدہ Wi‑Fi رابطے کی حالت live ہے؛ اس مرحلے میں Android کے contacts، پیغامات یا call history ہم آہنگ نہیں ہوتے۔", pairingLimit: "Wi‑Fi: براہِ راست WebRTC pairing میں ایک بار استعمال ہونے والے QR اور تصدیق شدہ خفیہ data channel کا استعمال ہوتا ہے۔ STUN، TURN، HTTP یا relay server استعمال نہیں ہوتا۔ فون ڈیٹا کی ہم آہنگی اس مرحلے میں شامل نہیں۔", privacyCopy: "دونوں فون مشترک Wi‑Fi پر براہِ راست جڑتے ہیں۔ pairing میں P‑256 keys، تصدیق شدہ handshake اور AES‑GCM packets استعمال ہوتے ہیں۔ browser کی نجی keys IndexedDB میں ناقابلِ اخراج CryptoKey کے طور پر محفوظ ہیں، iOS Keychain vault نہیں؛ اس مرحلے میں فون کا مواد sync نہیں ہوتا۔",
      wifiTitle: "محفوظ Wi‑Fi", wifiDescription: "اسی Wi‑Fi پر Android فون سے براہِ راست جڑیں۔ signaling QR سے منتقل ہوتی ہے؛ کوئی server یا network relay نہیں۔", wifiDisconnected: "منسلک نہیں", wifiReady: "جوڑنے کے لیے تیار", wifiScanning: "Android کا یک بار استعمال ہونے والا QR اسکین کریں", wifiCreatingOffer: "خفیہ براہِ راست رابطہ بنایا جا رہا ہے…", wifiOfferReady: "آگے بڑھنے کے لیے یہ QR Android کو دکھائیں", wifiAwaitingAnswer: "Android پر دکھایا گیا جواب QR اسکین کریں", wifiAuthenticating: "دونوں فون کی تصدیق ہو رہی ہے…", wifiConnected: "محفوظ Wi‑Fi کنکشن کی تصدیق ہو گئی", wifiError: "کنکشن قائم نہیں ہو سکا", wifiPair: "جوڑیں / دوبارہ جوڑیں", wifiDisconnect: "منقطع کریں", wifiForget: "اس Android کو بھولیں", wifiForgetConfirm: "کیا اس browser سے Android pairing ہٹا دی جائے؟ اگر فون offline ہے تو محفوظ اعتماد ختم کرنے کے لیے Android پر بھی Forget منتخب کریں۔", wifiConfirmDevice: "کیا {device} سے براہِ راست جڑنا ہے؟ صرف اسی صورت جاری رکھیں جب یہ آپ کا Android فون ہو اور دونوں فون ایک ہی قابلِ اعتماد Wi‑Fi پر ہوں۔", wifiScanTitle: "Android pairing QR اسکین کریں", wifiScanHelp: "Android پر Wi‑Fi pairing card کھولیں اور نیا یک بار استعمال ہونے والا QR اسکین کریں۔", wifiOfferTitle: "Android کے لیے offer QR", wifiOfferHelp: "یہ اسکرین کھلی رکھیں اور QR کو Android companion سے اسکین کریں، پھر Android پر دکھایا گیا جواب QR اسکین کریں۔", wifiScanAnswer: "Android جواب QR اسکین کریں", wifiAnswerTitle: "Android کا جواب اسکین کریں", wifiAnswerHelp: "کیمرہ Android companion پر دکھائے گئے جواب QR کی طرف رکھیں۔", wifiCancel: "منسوخ", wifiCameraDenied: "pairing QR اسکین کرنے کے لیے کیمرے کی اجازت درکار ہے۔", wifiUnsupported: "HTTPS پر camera اور WebRTC والے تازہ iPhone Safari کا استعمال کریں۔", wifiCancelled: "Pairing منسوخ ہو گئی۔", wifiRemoteRevoked: "Android pairing ختم کر دی گئی۔", wifiLocalForgotten: "اس browser سے pairing ہٹا دی گئی۔ اگر Android offline تھا تو وہاں بھی اسے بھولیں۔", wifiSameNetwork: "دونوں فون ایک ہی Wi‑Fi پر ہونے چاہئیں؛ client isolation براہِ راست کنکشن روک سکتا ہے۔", wifiPairedDevice: "جوڑا ہوا Android: {device}", wifiNeedsAndroid: "پہلے Android پر pairing شروع کریں، پھر یہاں اس کا یک بار استعمال ہونے والا QR اسکین کریں۔", wifiExpired: "یک بار استعمال ہونے والا QR ختم ہو گیا۔ Android پر نیا QR بنائیں اور دوبارہ کوشش کریں۔", wifiWaiting: "Android کے offer اسکین کرنے کا انتظار…", wifiWrongCode: "یہ درست PhoneBridge Wi‑Fi pairing QR نہیں ہے۔", wifiConsent: "نئی iPhone شناخت کے لیے Android پر واضح منظوری ضروری ہے۔", wifiStatusConnected: "صرف تصدیق شدہ براہِ راست رابطہ — اس مرحلے میں فون ڈیٹا sync نہیں ہوتا۔"
    }
  };

  const callDialerCopy = {
    en: { dialerTitle: "Dial a number", dialerPlaceholder: "Enter phone number", dialerCall: "Call on Android", dialerClear: "Clear", dialerDelete: "Delete last digit", dialerHint: "This starts a call on Android. The PWA cannot transfer call audio; speak on the Android phone." },
    fa: { dialerTitle: "شماره‌گیری", dialerPlaceholder: "شماره تلفن را وارد کنید", dialerCall: "تماس از طریق Android", dialerClear: "پاک‌کردن", dialerDelete: "حذف رقم آخر", dialerHint: "تماس روی Android برقرار می‌شود. PWA صدای تماس را منتقل نمی‌کند؛ با گوشی Android صحبت کنید." },
    ar: { dialerTitle: "طلب رقم", dialerPlaceholder: "أدخل رقم الهاتف", dialerCall: "اتصال عبر Android", dialerClear: "مسح", dialerDelete: "حذف الرقم الأخير", dialerHint: "سيُجرى الاتصال على Android. لا يستطيع PWA نقل صوت المكالمة؛ تحدث عبر هاتف Android." },
    id: { dialerTitle: "Panggil nomor", dialerPlaceholder: "Masukkan nomor telepon", dialerCall: "Panggil melalui Android", dialerClear: "Hapus", dialerDelete: "Hapus digit terakhir", dialerHint: "Panggilan dimulai di Android. PWA tidak dapat meneruskan audio panggilan; berbicaralah melalui ponsel Android." },
    "zh-Hans": { dialerTitle: "拨打号码", dialerPlaceholder: "输入电话号码", dialerCall: "通过 Android 拨打", dialerClear: "清除", dialerDelete: "删除最后一位", dialerHint: "通话将在 Android 上拨出。PWA 无法传输通话音频，请使用 Android 手机通话。" },
    tr: { dialerTitle: "Numara çevir", dialerPlaceholder: "Telefon numarasını girin", dialerCall: "Android'den ara", dialerClear: "Temizle", dialerDelete: "Son rakamı sil", dialerHint: "Arama Android'de başlatılır. PWA arama sesini aktaramaz; Android telefon üzerinden konuşun." },
    ur: { dialerTitle: "نمبر ملائیں", dialerPlaceholder: "فون نمبر درج کریں", dialerCall: "Android سے کال کریں", dialerClear: "صاف کریں", dialerDelete: "آخری ہندسہ مٹائیں", dialerHint: "کال Android پر شروع ہوگی۔ PWA کال کی آواز منتقل نہیں کر سکتی؛ Android فون سے بات کریں۔" }
  };

  Object.keys(callDialerCopy).forEach(function (language) {
    Object.assign(copy[language], callDialerCopy[language]);
  });

  const callRequestCopy = {
    en: { callRequestTimeout: "Android did not answer the call request. Check the connection and try again.", callAccessRefresh: "Check Android permissions again" },
    fa: { callRequestTimeout: "Android به درخواست تماس پاسخ نداد. اتصال را بررسی کنید و دوباره تلاش کنید.", callAccessRefresh: "بررسی دوبارهٔ مجوزهای Android" },
    ar: { callRequestTimeout: "لم يرد Android على طلب المكالمة. تحقق من الاتصال وحاول مرة أخرى.", callAccessRefresh: "تحقّق من أذونات Android مرة أخرى" },
    id: { callRequestTimeout: "Android tidak menanggapi permintaan panggilan. Periksa koneksi dan coba lagi.", callAccessRefresh: "Periksa lagi izin Android" },
    "zh-Hans": { callRequestTimeout: "Android 没有响应通话请求。请检查连接后重试。", callAccessRefresh: "再次检查 Android 权限" },
    tr: { callRequestTimeout: "Android arama isteğine yanıt vermedi. Bağlantıyı kontrol edip tekrar deneyin.", callAccessRefresh: "Android izinlerini yeniden denetle" },
    ur: { callRequestTimeout: "Android نے کال کی درخواست کا جواب نہیں دیا۔ ربط جانچیں اور دوبارہ کوشش کریں۔", callAccessRefresh: "Android کی اجازتیں دوبارہ جانچیں" }
  };

  Object.keys(callRequestCopy).forEach(function (language) {
    Object.assign(copy[language], callRequestCopy[language]);
  });

  const signalingCopy = {
    en: {
      wifiDescription: "Scan Android’s signed one-time QR on the iPhone, confirm its key fingerprint, then exchange signaling automatically. Both phones must use the same Wi-Fi; a short-lived HTTPS service carries signaling only.",
      wifiConfirmDevice: "Pair directly with {device} (key fingerprint {fingerprint})? Continue only if this is your Android phone and both phones use the same trusted Wi-Fi.",
      wifiWaiting: "Exchanging short-lived signed signaling automatically…",
      pairingLimit: "Wi-Fi pairing uses one signed Android QR scan and a short-lived HTTPS signaling service. The service carries only authenticated offer/answer data for up to 150 seconds; WebRTC data stays direct and end-to-end encrypted. Both phones must use the same Wi-Fi. No STUN, TURN or payload relay is used.",
      privacyCopy: "The phones connect directly over shared Wi-Fi. A short-lived HTTPS service transports signed offer/answer data and stores only a token hash with an expiring room; it never carries messages, contacts or files. P-256 identities, mutual authentication and AES-GCM protect the direct data channel. Browser private keys are non-extractable CryptoKeys in IndexedDB, not an iOS Keychain vault."
    },
    fa: {
      wifiDescription: "QR امضاشده و یک‌بارمصرف Android را با آیفون اسکن کنید، اثرانگشت کلید را تأیید کنید و تبادل signaling را خودکار انجام دهید. هر دو گوشی باید روی یک Wi‑Fi باشند؛ سرویس HTTPS کوتاه‌عمر فقط signaling را منتقل می‌کند.",
      wifiConfirmDevice: "مستقیماً به {device} با اثرانگشت کلید {fingerprint} وصل شوید؟ فقط اگر این گوشی Android شماست و هر دو گوشی روی Wi‑Fi مطمئن مشترک‌اند ادامه دهید.",
      wifiWaiting: "در حال تبادل خودکار signaling امضاشده و کوتاه‌عمر…",
      pairingLimit: "جفت‌سازی Wi‑Fi با اسکن یک QR امضاشدهٔ Android و سرویس HTTPS کوتاه‌عمر انجام می‌شود. سرویس فقط offer/answer احراز هویت‌شده را حداکثر ۱۵۰ ثانیه منتقل می‌کند؛ دادهٔ WebRTC مستقیم و سرتاسری رمزگذاری‌شده می‌ماند. هر دو گوشی باید روی Wi‑Fi مشترک باشند. از STUN، TURN یا relay داده استفاده نمی‌شود.",
      privacyCopy: "گوشی‌ها مستقیماً روی Wi‑Fi مشترک وصل می‌شوند. سرویس HTTPS کوتاه‌عمر offer/answer امضاشده را جابه‌جا می‌کند و فقط هش توکن را همراه اتاق زمان‌دار نگه می‌دارد؛ پیام، مخاطب یا فایل را منتقل نمی‌کند. هویت‌های P‑256، احراز هویت دوطرفه و AES‑GCM از کانال مستقیم محافظت می‌کنند. کلید خصوصی مرورگر CryptoKey غیرقابل‌استخراج در IndexedDB است، نه خزانهٔ iOS Keychain."
    },
    ar: {
      wifiDescription: "امسح QR Android الموقّع لمرة واحدة على iPhone، وأكّد بصمة المفتاح، ثم يتم تبادل الإشارات تلقائيًا. يجب أن يكون الهاتفان على شبكة Wi‑Fi نفسها؛ خدمة HTTPS قصيرة العمر تنقل الإشارات فقط.",
      wifiConfirmDevice: "هل تريد الاقتران مباشرةً مع {device} (بصمة المفتاح {fingerprint})؟ تابع فقط إذا كان هذا هاتف Android الخاص بك وكان الهاتفان على Wi‑Fi موثوق واحد.",
      wifiWaiting: "جارٍ تبادل الإشارات الموقّعة قصيرة العمر تلقائيًا…",
      pairingLimit: "يستخدم إقران Wi‑Fi مسح QR واحدًا موقّعًا من Android وخدمة HTTPS قصيرة العمر. تنقل الخدمة بيانات offer/answer الموثقة فقط لمدة تصل إلى 150 ثانية؛ وتبقى بيانات WebRTC مباشرة ومشفرة من طرف إلى طرف. يجب أن يكون الهاتفان على Wi‑Fi نفسها. لا يُستخدم STUN أو TURN أو ترحيل للبيانات.",
      privacyCopy: "يتصل الهاتفان مباشرة عبر Wi‑Fi مشتركة. تنقل خدمة HTTPS قصيرة العمر بيانات offer/answer الموقّعة وتخزن تجزئة الرمز فقط في غرفة منتهية الصلاحية؛ ولا تنقل الرسائل أو جهات الاتصال أو الملفات. تحمي هويات P‑256 والمصادقة المتبادلة وAES-GCM قناة البيانات المباشرة. مفاتيح المتصفح الخاصة غير قابلة للاستخراج في IndexedDB، وليست خزنة iOS Keychain."
    },
    id: {
      wifiDescription: "Pindai QR Android bertanda tangan sekali pakai di iPhone, konfirmasi sidik jari kuncinya, lalu signaling bertukar otomatis. Kedua ponsel harus memakai Wi-Fi yang sama; layanan HTTPS berumur singkat hanya membawa signaling.",
      wifiConfirmDevice: "Pasangkan langsung dengan {device} (sidik jari kunci {fingerprint})? Lanjutkan hanya jika ini ponsel Android Anda dan keduanya memakai Wi-Fi tepercaya yang sama.",
      wifiWaiting: "Bertukar signaling bertanda tangan yang singkat secara otomatis…",
      pairingLimit: "Pairing Wi-Fi memakai satu pemindaian QR Android bertanda tangan dan layanan signaling HTTPS berumur singkat. Layanan hanya membawa offer/answer terautentikasi hingga 150 detik; data WebRTC tetap langsung dan terenkripsi end-to-end. Kedua ponsel harus memakai Wi-Fi yang sama. Tidak ada STUN, TURN, atau relay payload.",
      privacyCopy: "Kedua ponsel terhubung langsung melalui Wi-Fi yang sama. Layanan HTTPS sementara membawa offer/answer bertanda tangan dan hanya menyimpan hash token dalam ruang yang kedaluwarsa; layanan tidak membawa pesan, kontak, atau file. Identitas P-256, autentikasi timbal balik, dan AES-GCM melindungi kanal langsung. Kunci privat browser adalah CryptoKey non-ekstraktabel di IndexedDB, bukan brankas iOS Keychain."
    },
    "zh-Hans": {
      wifiDescription: "在 iPhone 上扫描 Android 签名的一次性 QR，确认密钥指纹后，信令会自动交换。两部手机必须使用同一 Wi-Fi；短期 HTTPS 服务仅传递信令。",
      wifiConfirmDevice: "要与 {device} 直接配对吗（密钥指纹 {fingerprint}）？仅当这是您的 Android 手机且两部手机位于可信的同一 Wi-Fi 时继续。",
      wifiWaiting: "正在自动交换短期签名信令…",
      pairingLimit: "Wi-Fi 配对只需扫描一次 Android 签名 QR，并使用短期 HTTPS 信令服务。服务最多 150 秒传递经过身份验证的 offer/answer；WebRTC 数据仍是端到端加密直连。两部手机必须使用同一 Wi-Fi。不使用 STUN、TURN 或数据中继。",
      privacyCopy: "两部手机通过同一 Wi-Fi 直接连接。短期 HTTPS 服务传输签名的 offer/answer，并且只在会过期的房间中保存令牌哈希；不会传输消息、联系人或文件。P-256 身份、双向身份验证和 AES-GCM 保护直连数据通道。浏览器私钥以不可导出的 CryptoKey 存储在 IndexedDB 中，并非 iOS Keychain。"
    },
    tr: {
      wifiDescription: "iPhone’da Android’in imzalı, tek kullanımlık QR kodunu tarayın, anahtar parmak izini doğrulayın; sinyalleşme otomatik aktarılır. İki telefon aynı Wi-Fi’da olmalı; kısa ömürlü HTTPS hizmeti yalnızca sinyalleşmeyi taşır.",
      wifiConfirmDevice: "{device} ile doğrudan eşleştirilsin mi (anahtar parmak izi {fingerprint})? Yalnızca bu sizin Android telefonunuzsa ve ikisi de aynı güvenilir Wi-Fi’daysa devam edin.",
      wifiWaiting: "Kısa ömürlü imzalı sinyalleşme otomatik olarak aktarılıyor…",
      pairingLimit: "Wi-Fi eşleştirmesi tek bir imzalı Android QR taraması ve kısa ömürlü HTTPS sinyalleşme hizmeti kullanır. Hizmet, kimliği doğrulanmış offer/answer verisini en fazla 150 saniye taşır; WebRTC verisi doğrudan ve uçtan uca şifreli kalır. İki telefon aynı Wi-Fi’da olmalıdır. STUN, TURN veya veri relay’i kullanılmaz.",
      privacyCopy: "Telefonlar aynı Wi-Fi üzerinden doğrudan bağlanır. Kısa ömürlü HTTPS hizmeti imzalı offer/answer verisini taşır ve yalnızca süresi dolan odada token hash’ini saklar; mesaj, kişi veya dosya taşımaz. P-256 kimlikleri, karşılıklı doğrulama ve AES-GCM doğrudan veri kanalını korur. Tarayıcı özel anahtarları IndexedDB’de dışa aktarılamayan CryptoKey olarak saklanır; iOS Keychain değildir."
    },
    ur: {
      wifiDescription: "آئی فون پر Android کا دستخط شدہ ایک بار استعمال ہونے والا QR اسکین کریں، key fingerprint کی تصدیق کریں، پھر signaling خودکار طور پر منتقل ہوگی۔ دونوں فون ایک ہی Wi‑Fi پر ہوں؛ مختصر مدت کی HTTPS سروس صرف signaling لے جاتی ہے۔",
      wifiConfirmDevice: "کیا {device} سے براہِ راست pairing کریں (key fingerprint {fingerprint})؟ صرف اسی صورت جاری رکھیں جب یہ آپ کا Android فون ہو اور دونوں فون ایک ہی قابلِ اعتماد Wi‑Fi پر ہوں۔",
      wifiWaiting: "مختصر مدت کی دستخط شدہ signaling خودکار طور پر منتقل ہو رہی ہے…",
      pairingLimit: "Wi‑Fi pairing میں Android کے دستخط شدہ QR کا ایک اسکین اور مختصر مدت کی HTTPS signaling سروس استعمال ہوتی ہے۔ سروس زیادہ سے زیادہ 150 سیکنڈ تک صرف تصدیق شدہ offer/answer منتقل کرتی ہے؛ WebRTC data براہِ راست end-to-end خفیہ رہتا ہے۔ دونوں فون ایک ہی Wi‑Fi پر ہوں۔ STUN، TURN یا payload relay استعمال نہیں ہوتا۔",
      privacyCopy: "دونوں فون مشترک Wi‑Fi پر براہِ راست جڑتے ہیں۔ مختصر مدت کی HTTPS سروس دستخط شدہ offer/answer منتقل کرتی ہے اور صرف ختم ہونے والے کمرے میں token hash محفوظ کرتی ہے؛ پیغامات، contacts یا فائلیں نہیں لے جاتی۔ P‑256 identities، باہمی تصدیق اور AES‑GCM براہِ راست data channel کی حفاظت کرتے ہیں۔ browser کی نجی keys IndexedDB میں ناقابلِ اخراج CryptoKey ہیں، iOS Keychain نہیں۔"
    }
  };
  const liveWorkflowCopy = {
    en: {
      pairingUnavailable: "Pair with Android’s one-time Wi-Fi QR to sync real calls, messages, contacts and call history. Nothing is shown as live until the encrypted connection is authenticated.",
      liveUnavailable: "Connect to Android over Wi-Fi to sync real phone data. Nothing is presented as live until the encrypted connection is authenticated.",
      wifiStatusConnected: "Direct connection authenticated; phone data is syncing now.",
      smsLimit: "SMS replies and live message sync use Android’s read, receive and send SMS permissions. The PWA cannot read or send iPhone SMS.",
      callLimit: "Calls requested from the PWA are handed to Android; call history and live call events sync when Android grants call and call-log permissions. Cellular call audio, CallKit and iPhone call control are unavailable.",
      liveCallTitle: "Call on Android",
      callStarting: "Starting the call on Android…",
      callRinging: "Ringing on Android…",
      callActiveAndroid: "Call in progress on Android",
      callAnswer: "Answer on Android",
      callEnd: "End call",
      callLogMissing: "Android has not granted the call-log permission, so call history cannot be synced. Allow it in the PhoneBridge app on Android.",
      callPhoneMissing: "Android has not granted the call permission, so calls cannot be placed from the PWA.",
      callControlPermissionMissing: "Android has not granted the phone-call permission, so answer and end controls are unavailable.",
      incomingCallToast: "Incoming call from {name} on Android",
      privateNumber: "Private number",
      unknownNumber: "Unknown number",
      payphoneNumber: "Payphone",
      notifyLimit: "A new SMS can appear while the page is open and connected. iOS Safari may suspend the page in the background; no persistent background socket or push notifications are provided.",
      filesLimit: "Files up to 12 MB are sent over the encrypted Wi-Fi channel, verified with SHA-256 and saved by Android.",
      audioLimit: "Cellular call audio and speaker routing are not available in a web page. Calls requested from the PWA stay on the Android phone.",
      storageLimit: "Browser pairing CryptoKeys are non-extractable and kept in IndexedDB, not the iOS Keychain; browser storage can be cleared.",
      liveStorageNote: "Synced phone data is kept in memory for this session only and is cleared on forget or page close. Sample data and preferences stay in browser storage."
    },
    fa: {
      pairingUnavailable: "برای همگام‌سازی واقعی تماس‌ها، پیام‌ها، مخاطبان و سابقهٔ تماس، QR یک‌بارمصرف Wi‑Fi Android را اسکن کنید. تا وقتی اتصال رمزگذاری‌شده احراز هویت نشود، چیزی زنده نمایش داده نمی‌شود.",
      liveUnavailable: "برای همگام‌سازی دادهٔ واقعی گوشی، از Wi‑Fi به Android وصل شوید. تا پیش از احراز هویت اتصال رمزگذاری‌شده، چیزی زنده نمایش داده نمی‌شود.",
      wifiStatusConnected: "اتصال مستقیم احراز هویت شد؛ دادهٔ گوشی در حال همگام‌سازی است.",
      smsLimit: "پاسخ پیامک و همگام‌سازی زندهٔ پیام‌ها با مجوزهای خواندن، دریافت و ارسال پیامک Android انجام می‌شود. PWA نمی‌تواند پیامک آیفون را بخواند یا بفرستد.",
      callLimit: "تماس‌های درخواستی از PWA به Android سپرده می‌شوند؛ سابقه و رویدادهای زندهٔ تماس وقتی Android مجوز تماس و سابقهٔ تماس را بدهد همگام می‌شوند. صدای تماس سلولی، CallKit و کنترل تماس آیفون در دسترس نیست.",
      liveCallTitle: "تماس روی Android",
      callStarting: "در حال شروع تماس روی Android…",
      callRinging: "در حال زنگ خوردن روی Android…",
      callActiveAndroid: "تماس روی Android در جریان است",
      callAnswer: "پاسخ روی Android",
      callEnd: "پایان تماس",
      callLogMissing: "Android مجوز سابقهٔ تماس را نداده، بنابراین سابقهٔ تماس‌ها همگام نمی‌شود. آن را در برنامهٔ PhoneBridge روی Android بدهید.",
      callPhoneMissing: "Android مجوز تماس را نداده، بنابراین تماس از PWA برقرار نمی‌شود.",
      callControlPermissionMissing: "Android مجوز کنترل تماس را نداده، بنابراین دکمه‌های پاسخ و پایان در دسترس نیست.",
      incomingCallToast: "تماس ورودی از {name} روی Android",
      privateNumber: "شمارهٔ خصوصی",
      unknownNumber: "شمارهٔ ناشناس",
      payphoneNumber: "تلفن عمومی",
      notifyLimit: "پیامک تازه فقط وقتی صفحه باز و متصل است نمایش داده می‌شود. iOS Safari ممکن است صفحه را در پس‌زمینه معلق کند؛ اتصال دائمی پس‌زمینه و اعلان push فراهم نیست.",
      filesLimit: "فایل‌های تا ۱۲ مگابایت از کانال رمزگذاری‌شدهٔ Wi‑Fi فرستاده، با SHA‑256 بررسی و در Android ذخیره می‌شوند.",
      audioLimit: "صدای تماس سلولی و انتخاب بلندگو در صفحهٔ وب در دسترس نیست. تماس‌های درخواستی از PWA روی گوشی Android ادامه می‌یابند.",
      storageLimit: "کلیدهای رمزنگاری جفت‌سازی CryptoKey غیرقابل‌استخراج در IndexedDB مرورگر هستند، نه خزانهٔ Keychain آیفون؛ مرورگر می‌تواند آن‌ها را پاک کند.",
      liveStorageNote: "دادهٔ همگام‌شدهٔ گوشی فقط در حافظهٔ همین نشست نگه داشته می‌شود و با فراموش‌کردن یا بستن صفحه پاک می‌شود. دادهٔ نمونه و ترجیحات در ذخیره‌سازی مرورگر می‌مانند."
    },
    ar: {
      pairingUnavailable: "اقرن مع Android عبر رمز QR لمرة واحدة باستخدام Wi-Fi لمزامنة المكالمات والرسائل وجهات الاتصال وسجل المكالمات الحقيقي. لا يُعرض شيء كمباشر حتى تتم مصادقة الاتصال المشفر.",
      liveUnavailable: "اتصل بـ Android عبر Wi-Fi لمزامنة بيانات الهاتف الحقيقية. لا يُعرض شيء كمباشر حتى تتم مصادقة الاتصال المشفر.",
      wifiStatusConnected: "تم توثيق الاتصال المباشر؛ تتم مزامنة بيانات الهاتف الآن.",
      smsLimit: "تُرسل الردود وتُزامن الرسائل الحية بأذونات قراءة واستقبال وإرسال SMS في Android. لا يستطيع التطبيق قراءة رسائل iPhone أو إرسالها.",
      callLimit: "تُسلَّم المكالمات المطلوبة من التطبيق إلى Android؛ يُزامَن سجل المكالمات وأحداث المكالمات المباشرة عندما يمنح Android أذونات المكالمات وسجل المكالمات. صوت المكالمات الخلوية وCallKit والتحكم بمكالمات iPhone غير متاحة.",
      liveCallTitle: "مكالمة على Android",
      callStarting: "جارٍ بدء المكالمة على Android…",
      callRinging: "الرنين على Android…",
      callActiveAndroid: "مكالمة جارية على Android",
      callAnswer: "الرد على Android",
      callEnd: "إنهاء المكالمة",
      callLogMissing: "لم يمنح Android إذن سجل المكالمات، لذلك لا يمكن مزامنة السجل. امنحه في تطبيق PhoneBridge على Android.",
      callPhoneMissing: "لم يمنح Android إذن الاتصال، لذلك لا يمكن إجراء مكالمات من التطبيق.",
      callControlPermissionMissing: "لم يمنح Android إذن التحكم بالمكالمات، لذا يتعذر استخدام أزرار الرد والإنهاء.",
      incomingCallToast: "مكالمة واردة من {name} على Android",
      privateNumber: "رقم خاص",
      unknownNumber: "رقم غير معروف",
      payphoneNumber: "هاتف عام",
      notifyLimit: "تظهر رسالة SMS الجديدة فقط أثناء فتح الصفحة واتصالها. قد يعلق Safari على iOS الصفحة في الخلفية؛ لا توجد سوكت خلفية دائمة أو إشعارات دفع.",
      filesLimit: "تُرسل الملفات حتى 12 ميغابايت عبر قناة Wi-Fi المشفرة، ويتحقق Android منها بـ SHA-256 ويحفظها.",
      audioLimit: "صوت المكالمات الخلوية وتوجيه مكبر الصوت غير متاح في صفحة ويب. تبقى المكالمات المطلوبة من التطبيق على هاتف Android.",
      storageLimit: "مفاتيح التشفير في المتصفح CryptoKey غير قابلة للاستخراج في IndexedDB وليست خزنة iOS Keychain؛ يمكن للمتصفح مسحها.",
      liveStorageNote: "تُحفظ بيانات الهاتف المتزامنة في الذاكرة لهذه الجلسة فقط وتُمسح عند النسيان أو إغلاق الصفحة. تبقى البيانات التجريبية والتفضيلات في تخزين المتصفح."
    },
    id: {
      pairingUnavailable: "Pasangkan dengan Android melalui QR Wi‑Fi sekali pakai untuk menyinkronkan panggilan, pesan, kontak, dan riwayat panggilan nyata. Tidak ada yang ditampilkan langsung sampai koneksi terenkripsi diautentikasi.",
      liveUnavailable: "Hubungkan ke Android lewat Wi‑Fi untuk menyinkronkan data ponsel nyata. Tidak ada yang ditampilkan langsung sampai koneksi terenkripsi diautentikasi.",
      wifiStatusConnected: "Koneksi langsung terautentikasi; data ponsel sedang disinkronkan.",
      smsLimit: "Balasan dan sinkronisasi pesan memakai izin baca/terima/kirim SMS Android. PWA tidak dapat membaca atau mengirim SMS iPhone.",
      callLimit: "Panggilan yang diminta dari PWA diteruskan ke Android; riwayat dan peristiwa panggilan langsung disinkronkan saat Android memberikan izin panggilan dan riwayat panggilan. Audio panggilan seluler, CallKit, dan kontrol panggilan iPhone tidak tersedia.",
      liveCallTitle: "Panggilan di Android",
      callStarting: "Memulai panggilan di Android…",
      callRinging: "Berdering di Android…",
      callActiveAndroid: "Panggilan berlangsung di Android",
      callAnswer: "Jawab di Android",
      callEnd: "Akhiri panggilan",
      callLogMissing: "Android belum memberikan izin riwayat panggilan, jadi riwayat panggilan tidak dapat disinkronkan. Izinkan di aplikasi PhoneBridge di Android.",
      callPhoneMissing: "Android belum memberikan izin panggilan, jadi panggilan tidak dapat dilakukan dari PWA.",
      callControlPermissionMissing: "Android belum memberikan izin kontrol panggilan, jadi tombol jawab dan akhiri tidak tersedia.",
      incomingCallToast: "Panggilan masuk dari {name} di Android",
      privateNumber: "Nomor privat",
      unknownNumber: "Nomor tidak dikenal",
      payphoneNumber: "Telepon umum",
      notifyLimit: "SMS baru dapat muncul saat halaman terbuka dan terhubung. iOS Safari dapat menangguhkan halaman di latar belakang; soket latar persisten dan notifikasi push tidak disediakan.",
      filesLimit: "File hingga 12 MB dikirim lewat kanal Wi‑Fi terenkripsi, diverifikasi dengan SHA-256, dan disimpan oleh Android.",
      audioLimit: "Audio panggilan seluler dan perutean speaker tidak tersedia di halaman web. Panggilan yang diminta dari PWA tetap di ponsel Android.",
      storageLimit: "Kunci enkripsi browser CryptoKey non-ekstraktabel di IndexedDB, bukan brankas iOS Keychain; penyimpanan browser dapat dihapus.",
      liveStorageNote: "Data ponsel yang disinkronkan hanya disimpan di memori selama sesi ini dan dihapus saat lupa atau menutup halaman. Data contoh dan preferensi tetap di penyimpanan browser."
    },
    "zh-Hans": {
      pairingUnavailable: "扫描 Android 的一次性 Wi‑Fi QR 以同步真实的通话、信息、联系人和通话记录。加密连接通过身份验证前，不会把任何内容显示为实时数据。",
      liveUnavailable: "通过 Wi‑Fi 连接 Android 以同步真实手机数据。加密连接通过身份验证前，不会把任何内容显示为实时数据。",
      wifiStatusConnected: "直连已通过身份验证，正在同步手机数据。",
      smsLimit: "短信回复和实时消息同步使用 Android 的读取/接收/发送短信权限。PWA 无法读取或发送 iPhone 短信。",
      callLimit: "从 PWA 发起的通话会交给 Android 处理；Android 授予通话和通话记录权限后，通话记录与实时通话事件会同步。蜂窝通话音频、CallKit 和 iPhone 通话控制不可用。",
      liveCallTitle: "Android 上的通话",
      callStarting: "正在 Android 上发起通话…",
      callRinging: "Android 正在响铃…",
      callActiveAndroid: "Android 通话进行中",
      callAnswer: "在 Android 上接听",
      callEnd: "挂断",
      callLogMissing: "Android 尚未授予通话记录权限，因此无法同步通话记录。请在 Android 上的 PhoneBridge 应用中允许该权限。",
      callPhoneMissing: "Android 尚未授予通话权限，因此无法从 PWA 拨打电话。",
      callControlPermissionMissing: "Android 尚未授予通话控制权限，因此无法使用接听和挂断按钮。",
      incomingCallToast: "来自 {name} 的来电（Android）",
      privateNumber: "私人号码",
      unknownNumber: "未知号码",
      payphoneNumber: "公用电话",
      notifyLimit: "新短信只会在页面打开且已连接时显示。iOS Safari 可能在后台暂停页面；不提供持久后台套接字或推送通知。",
      filesLimit: "不超过 12 MB 的文件通过加密 Wi‑Fi 通道发送，由 Android 用 SHA-256 校验后保存。",
      audioLimit: "网页无法提供蜂窝通话音频和扬声器路由。从 PWA 发起的通话仍在 Android 手机上继续。",
      storageLimit: "配对的浏览器加密密钥是 IndexedDB 中不可导出的 CryptoKey，不是 iOS Keychain；浏览器存储可能被清除。",
      liveStorageNote: "同步的手机数据仅保留在本次会话的内存中，忘记配对或关闭页面时清除。示例数据和偏好保存在浏览器存储中。"
    },
    tr: {
      pairingUnavailable: "Gerçek aramaları, mesajları, kişileri ve arama geçmişini eşitlemek için Android’in tek kullanımlık Wi‑Fi QR kodunu tarayın. Şifreli bağlantı doğrulanana kadar hiçbir şey canlı gösterilmez.",
      liveUnavailable: "Gerçek telefon verilerini eşitlemek için Wi‑Fi üzerinden Android’e bağlanın. Şifreli bağlantı doğrulanana kadar hiçbir şey canlı gösterilmez.",
      wifiStatusConnected: "Doğrudan bağlantı doğrulandı; telefon verileri eşitleniyor.",
      smsLimit: "SMS yanıtları ve canlı mesaj eşitlemesi Android’in SMS okuma/alma/gönderme izinlerini kullanır. PWA iPhone SMS’lerini okuyamaz veya gönderemez.",
      callLimit: "PWA’dan istenen aramalar Android’e iletilir; Android arama ve arama geçmişi izinlerini verdiğinde arama geçmişi ve canlı arama olayları eşitlenir. Hücresel arama sesi, CallKit ve iPhone arama denetimi kullanılamaz.",
      liveCallTitle: "Android’de arama",
      callStarting: "Android’de arama başlatılıyor…",
      callRinging: "Android’de çalıyor…",
      callActiveAndroid: "Android’de arama sürüyor",
      callAnswer: "Android’de yanıtla",
      callEnd: "Aramayı bitir",
      callLogMissing: "Android arama geçmişi iznini vermedi; bu yüzden arama geçmişi eşitlenemiyor. Android’de PhoneBridge uygulamasında izin verin.",
      callPhoneMissing: "Android arama iznini vermedi; bu yüzden PWA’dan arama yapılamıyor.",
      callControlPermissionMissing: "Android arama denetimi iznini vermedi; bu yüzden yanıtla ve bitir düğmeleri kullanılamıyor.",
      incomingCallToast: "Android’de {name} araması geliyor",
      privateNumber: "Gizli numara",
      unknownNumber: "Bilinmeyen numara",
      payphoneNumber: "Ankesörlü telefon",
      notifyLimit: "Yeni SMS yalnızca sayfa açık ve bağlıyken görünebilir. iOS Safari sayfayı arka planda askıya alabilir; kalıcı arka plan soketi veya push bildirimi sunulmaz.",
      filesLimit: "12 MB’a kadar dosyalar şifreli Wi‑Fi kanalından gönderilir, SHA-256 ile doğrulanır ve Android tarafından kaydedilir.",
      audioLimit: "Hücresel arama sesi ve hoparlör yönlendirmesi web sayfasında kullanılamaz. PWA’dan istenen aramalar Android telefonunda sürer.",
      storageLimit: "Tarayıcı eşleştirme şifreleme anahtarları IndexedDB’de dışa aktarılamayan CryptoKey’lerdir, iOS Keychain değildir; tarayıcı depolaması silinebilir.",
      liveStorageNote: "Eşitlenen telefon verileri yalnızca bu oturumun belleğinde tutulur; unutma veya sayfayı kapatmada silinir. Örnek veriler ve tercihler tarayıcı depolamasında kalır."
    },
    ur: {
      pairingUnavailable: "اصل کالز، پیغامات، contacts اور call history ہم آہنگ کرنے کے لیے Android کا یک بار استعمال ہونے والا Wi‑Fi QR اسکین کریں۔ تصدیق شدہ خفیہ ربط سے پہلے کچھ بھی live نہیں دکھایا جاتا۔",
      liveUnavailable: "اصل فون ڈیٹا ہم آہنگ کرنے کے لیے Wi‑Fi پر Android سے جڑیں۔ تصدیق شدہ خفیہ ربط سے پہلے کچھ بھی live نہیں دکھایا جاتا۔",
      wifiStatusConnected: "براہِ راست ربط کی تصدیق ہو گئی؛ فون ڈیٹا ہم آہنگ کیا جا رہا ہے۔",
      smsLimit: "SMS جوابات اور live پیغامات Android کے SMS پڑھنے/وصول/بھیجنے کی اجازتوں سے ہم آہنگ ہوتے ہیں۔ PWA iPhone کے SMS نہیں پڑھ یا بھیج سکتی۔",
      callLimit: "PWA سے مانگی گئی کالیں Android کو دی جاتی ہیں؛ Android کے کال اور کال ہسٹری اجازتیں دینے پر کال ہسٹری اور لائیو کال واقعات ہم آہنگ ہوتے ہیں۔ سیلولر کال آڈیو، CallKit اور iPhone کال کنٹرول دستیاب نہیں۔",
      liveCallTitle: "Android پر کال",
      callStarting: "Android پر کال شروع ہو رہی ہے…",
      callRinging: "Android پر گھنٹی بج رہی ہے…",
      callActiveAndroid: "Android پر کال جاری ہے",
      callAnswer: "Android پر جواب دیں",
      callEnd: "کال ختم کریں",
      callLogMissing: "Android نے کال ہسٹری کی اجازت نہیں دی، اس لیے کال ہسٹری ہم آہنگ نہیں ہو سکتی۔ Android پر PhoneBridge ایپ میں اجازت دیں۔",
      callPhoneMissing: "Android نے کال کی اجازت نہیں دی، اس لیے PWA سے کال نہیں کی جا سکتی۔",
      callControlPermissionMissing: "Android نے کال کنٹرول کی اجازت نہیں دی، اس لیے جواب اور ختم کرنے کے بٹن دستیاب نہیں۔",
      incomingCallToast: "Android پر {name} کی آنے والی کال",
      privateNumber: "نجی نمبر",
      unknownNumber: "نامعلوم نمبر",
      payphoneNumber: "پبلک فون",
      notifyLimit: "نیا SMS صرف صفحہ کھلا اور منسلک ہونے پر دکھائی دے سکتا ہے۔ iOS Safari صفحے کو پس منظر میں معطل کر سکتا ہے؛ مستقل پس منظر ساکٹ یا push اطلاعات فراہم نہیں۔",
      filesLimit: "12 MB تک فائلیں خفیہ Wi‑Fi چینل سے بھیجی جاتی ہیں، SHA‑256 سے جانچ کر Android محفوظ کرتا ہے۔",
      audioLimit: "ویب صفحے پر سیلولر کال آڈیو اور اسپیکر روٹنگ دستیاب نہیں۔ PWA سے مانگی گئی کالیں Android فون پر جاری رہتی ہیں۔",
      storageLimit: "براؤزر pairing CryptoKeys IndexedDB میں ناقابلِ اخراج ہیں، iOS Keychain نہیں؛ براؤزر اسٹوریج مٹ سکتی ہے۔",
      liveStorageNote: "ہم آہنگ فون ڈیٹا صرف اسی نشست کی میموری میں رہتا ہے اور forget یا صفحہ بند ہونے پر صاف ہو جاتا ہے۔ نمونہ ڈیٹا اور ترجیحات براؤزر اسٹوریج میں رہتے ہیں۔"
    }
  };

  const pairingQrGuidance = {
    en: "This is not the one-time Wi-Fi QR. In the Android companion, open Secure Wi-Fi → Show one-time Wi-Fi QR, then scan that code here. The legacy Bluetooth pairing QR is not for the PWA.",
    fa: "این QR یک‌بارمصرف Wi‑Fi نیست. در برنامهٔ Android، Secure Wi‑Fi ← Show one-time Wi-Fi QR را باز کنید و همان کد را اینجا اسکن کنید. QR قدیمی Bluetooth برای PWA نیست.",
    ar: "هذا ليس رمز Wi-Fi لمرة واحدة. في تطبيق Android افتح Secure Wi-Fi ← Show one-time Wi-Fi QR، ثم امسح هذا الرمز هنا. رمز Bluetooth القديم ليس مخصصًا لـ PWA.",
    id: "Ini bukan QR Wi-Fi sekali pakai. Di aplikasi Android, buka Secure Wi-Fi → Show one-time Wi-Fi QR, lalu pindai kode itu di sini. QR Bluetooth lama bukan untuk PWA.",
    "zh-Hans": "这不是一次性 Wi-Fi QR。请在 Android 配套应用中打开 Secure Wi-Fi → Show one-time Wi-Fi QR，然后在此扫描该码。旧版 Bluetooth 配对 QR 不适用于 PWA。",
    tr: "Bu, tek kullanımlık Wi-Fi QR kodu değil. Android uygulamasında Secure Wi-Fi → Show one-time Wi-Fi QR bölümünü açıp bu kodu burada tarayın. Eski Bluetooth eşleştirme QR’ı PWA için değildir.",
    ur: "یہ ایک بار استعمال ہونے والا Wi‑Fi QR نہیں ہے۔ Android ساتھی ایپ میں Secure Wi‑Fi → Show one-time Wi‑Fi QR کھولیں، پھر وہ کوڈ یہاں اسکین کریں۔ پرانا Bluetooth pairing QR، PWA کے لیے نہیں ہے۔"
  };
  Object.keys(liveWorkflowCopy).forEach(function (language) {
    Object.assign(copy[language], liveWorkflowCopy[language]);
  });

  const messageStatusCopy = {
    en: {
      smsStatusDelivered: "Delivered",
      smsStatusPending: "Pending",
      smsStatusFailed: "Not delivered",
      smsStatusRead: "Read",
      smsStatusUnread: "Unread",
      smsReadMissing: "Android has not granted the SMS read permission, so message conversations cannot be synced. Allow SMS permissions in the PhoneBridge app on Android.",
      contactsAccessDenied: "Android has not granted contact access, so the contact list is not mirrored. Allow Contacts permission in the PhoneBridge app on Android.",
      smsReceiveMissing: "Android has not granted the SMS receive permission, so new incoming messages will not appear live.",
      smsSendMissing: "Android has not granted the SMS send permission, so replies cannot be sent. Allow SMS permissions in the PhoneBridge app on Android.",
      smsUnsupported: "This Android device does not support sending SMS.",
      smsSending: "Sending through Android…",
      smsRejected: "Rejected by Android"
    },
    fa: {
      smsStatusDelivered: "تحویل شد",
      smsStatusPending: "در انتظار",
      smsStatusFailed: "تحویل نشد",
      smsStatusRead: "خوانده شد",
      smsStatusUnread: "خوانده‌نشده",
      smsReadMissing: "Android مجوز خواندن پیامک را نداده است، بنابراین گفتگوها همگام نمی‌شوند. مجوز SMS را در برنامهٔ PhoneBridge روی Android بدهید.",
      contactsAccessDenied: "Android اجازهٔ مخاطبان را نداده است، بنابراین فهرست مخاطبان آینه نمی‌شود. اجازهٔ Contacts را در برنامهٔ PhoneBridge روی Android بدهید.",
      smsReceiveMissing: "Android مجوز دریافت پیامک را نداده است، بنابراین پیام‌های تازهٔ ورودی به‌صورت زنده نمایش داده نمی‌شوند.",
      smsSendMissing: "Android مجوز ارسال پیامک را نداده است، بنابراین پاسخ ارسال نمی‌شود. مجوز SMS را در برنامهٔ PhoneBridge روی Android بدهید.",
      smsUnsupported: "این دستگاه Android از ارسال پیامک پشتیبانی نمی‌کند.",
      smsSending: "در حال ارسال از طریق Android…",
      smsRejected: "Android رد کرد"
    },
    ar: {
      smsStatusDelivered: "تم التسليم",
      smsStatusPending: "قيد الانتظار",
      smsStatusFailed: "لم يتم التسليم",
      smsStatusRead: "تمت القراءة",
      smsStatusUnread: "غير مقروءة",
      smsReadMissing: "لم يمنح Android إذن قراءة الرسائل، لذلك لا يمكن مزامنة المحادثات. امنح أذونات SMS في تطبيق PhoneBridge على Android.",
      contactsAccessDenied: "لم يمنح Android إذن جهات الاتصال، لذلك لا تُعكس قائمة جهات الاتصال. امنح إذن Contacts في تطبيق PhoneBridge على Android.",
      smsReceiveMissing: "لم يمنح Android إذن استقبال الرسائل، لذلك لن تظهر الرسائل الواردة الجديدة مباشرة.",
      smsSendMissing: "لم يمنح Android إذن إرسال الرسائل، لذلك لا يمكن إرسال الردود. امنح أذونات SMS في تطبيق PhoneBridge على Android.",
      smsUnsupported: "هذا الجهاز يعمل بنظام Android لا يدعم إرسال الرسائل.",
      smsSending: "جارٍ الإرسال عبر Android…",
      smsRejected: "رفضه Android"
    },
    id: {
      smsStatusDelivered: "Terkirim",
      smsStatusPending: "Tertunda",
      smsStatusFailed: "Tidak terkirim",
      smsStatusRead: "Dibaca",
      smsStatusUnread: "Belum dibaca",
      smsReadMissing: "Android belum memberikan izin baca SMS, jadi percakapan tidak dapat disinkronkan. Izinkan izin SMS di aplikasi PhoneBridge di Android.",
      contactsAccessDenied: "Android belum memberikan izin kontak, jadi daftar kontak tidak dicerminkan. Izinkan izin Contacts di aplikasi PhoneBridge di Android.",
      smsReceiveMissing: "Android belum memberikan izin terima SMS, jadi pesan masuk baru tidak akan muncul langsung.",
      smsSendMissing: "Android belum memberikan izin kirim SMS, jadi balasan tidak dapat dikirim. Izinkan izin SMS di aplikasi PhoneBridge di Android.",
      smsUnsupported: "Perangkat Android ini tidak mendukung pengiriman SMS.",
      smsSending: "Mengirim melalui Android…",
      smsRejected: "Ditolak oleh Android"
    },
    "zh-Hans": {
      smsStatusDelivered: "已送达",
      smsStatusPending: "等待送达",
      smsStatusFailed: "未送达",
      smsStatusRead: "已读",
      smsStatusUnread: "未读",
      smsReadMissing: "Android 尚未授予读取短信权限，因此无法同步会话。请在 Android 上的 PhoneBridge 应用中允许短信权限。",
      contactsAccessDenied: "Android 尚未授予通讯录权限，因此不镜像联系人列表。请在 Android 上的 PhoneBridge 应用中允许通讯录权限。",
      smsReceiveMissing: "Android 尚未授予接收短信权限，因此新的来信不会实时显示。",
      smsSendMissing: "Android 尚未授予发送短信权限，因此无法发送回复。请在 Android 上的 PhoneBridge 应用中允许短信权限。",
      smsUnsupported: "这台 Android 设备不支持发送短信。",
      smsSending: "正在通过 Android 发送…",
      smsRejected: "被 Android 拒绝"
    },
    tr: {
      smsStatusDelivered: "İletildi",
      smsStatusPending: "Bekliyor",
      smsStatusFailed: "İletilemedi",
      smsStatusRead: "Okundu",
      smsStatusUnread: "Okunmadı",
      smsReadMissing: "Android SMS okuma iznini vermedi; bu yüzden konuşmalar eşitlenemiyor. Android’de PhoneBridge uygulamasında SMS izinlerini verin.",
      contactsAccessDenied: "Android kişi erişimi vermedi; bu yüzden kişi listesi yansıtılmıyor. Android’de PhoneBridge uygulamasında Kişiler iznini verin.",
      smsReceiveMissing: "Android SMS alma iznini vermedi; bu yüzden yeni gelen mesajlar canlı görünmez.",
      smsSendMissing: "Android SMS gönderme iznini vermedi; bu yüzden yanıtlar gönderilemiyor. Android’de PhoneBridge uygulamasında SMS izinlerini verin.",
      smsUnsupported: "Bu Android cihazı SMS göndermeyi desteklemiyor.",
      smsSending: "Android üzerinden gönderiliyor…",
      smsRejected: "Android reddetti"
    },
    ur: {
      smsStatusDelivered: "ڈیلیور ہو گیا",
      smsStatusPending: "زیر التوا",
      smsStatusFailed: "ڈیلیور نہیں ہوا",
      smsStatusRead: "پڑھا گیا",
      smsStatusUnread: "نہیں پڑھا گیا",
      smsReadMissing: "Android نے SMS پڑھنے کی اجازت نہیں دی، اس لیے گفتگو ہم آہنگ نہیں ہو سکتیں۔ Android پر PhoneBridge ایپ میں SMS اجازتیں دیں۔",
      contactsAccessDenied: "Android نے رابطوں کی اجازت نہیں دی، اس لیے رابطوں کی فہرست منعکس نہیں ہوتی۔ Android پر PhoneBridge ایپ میں Contacts اجازت دیں۔",
      smsReceiveMissing: "Android نے SMS وصول کرنے کی اجازت نہیں دی، اس لیے نئے آنے والے پیغامات لائیو نہیں دکھیں گے۔",
      smsSendMissing: "Android نے SMS بھیجنے کی اجازت نہیں دی، اس لیے جوابات نہیں بھیجے جا سکتے۔ Android پر PhoneBridge ایپ میں SMS اجازتیں دیں۔",
      smsUnsupported: "یہ Android ڈیوائس SMS بھیجنے کی حمایت نہیں کرتی۔",
      smsSending: "Android کے ذریعے بھیجا جا رہا ہے…",
      smsRejected: "Android نے مسترد کیا"
    }
  };
  Object.keys(messageStatusCopy).forEach(function (language) {
    Object.assign(copy[language], messageStatusCopy[language]);
  });

  const siteMismatchGuidance = {
    en: "This QR was created for the PhoneBridge site {qr}, but this page is {page}. Open the pairing on {qr} and scan the QR there.",
    fa: "این QR برای سایت PhoneBridge روی {qr} ساخته شده، اما این صفحه {page} است. جفت‌سازی را روی {qr} باز کنید و QR را همان‌جا اسکن کنید.",
    ar: "أُنشئ رمز QR هذا لموقع PhoneBridge على {qr}، لكن هذه الصفحة هي {page}. افتح الإقران على {qr} وامسح الرمز هناك.",
    id: "QR ini dibuat untuk situs PhoneBridge {qr}, tetapi halaman ini {page}. Buka penyandingan di {qr} dan pindai QR di sana.",
    "zh-Hans": "此 QR 是为 {qr} 上的 PhoneBridge 网站生成的，但当前页面是 {page}。请在 {qr} 上打开配对并在那里扫描 QR。",
    tr: "Bu QR kod {qr} adresindeki PhoneBridge sitesi için oluşturuldu, ancak bu sayfa {page}. Eşleştirmeyi {qr} üzerinde açın ve QR kodu orada tarayın.",
    ur: "یہ QR سائٹ {qr} کے لیے بنایا گیا تھا، لیکن یہ صفحہ {page} ہے۔ pairing وہاں کھولیں اور QR وہیں اسکین کریں۔"
  };

  Object.keys(pairingQrGuidance).forEach(function (language) {
    copy[language].wifiWrongCode = pairingQrGuidance[language];
  });

  Object.keys(siteMismatchGuidance).forEach(function (language) {
    copy[language].wifiSiteMismatch = siteMismatchGuidance[language];
  });

  Object.keys(signalingCopy).forEach(function (language) {
    Object.assign(copy[language], signalingCopy[language]);
    ["wifiOfferTitle", "wifiOfferHelp", "wifiOfferReady", "wifiAwaitingAnswer", "wifiScanAnswer", "wifiAnswerTitle", "wifiAnswerHelp", "wifiConsent"].forEach(function (key) { delete copy[language][key]; });
  });

  root.PhoneBridgeWifiCopy = copy;
  if (typeof module !== "undefined" && module.exports) module.exports = copy;
})(typeof window !== "undefined" ? window : globalThis);
