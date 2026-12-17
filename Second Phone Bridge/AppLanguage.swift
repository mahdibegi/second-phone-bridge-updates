import Foundation

// The system language is used on first launch; the choice can be changed at any time in Settings.
enum AppLanguage: String, CaseIterable, Identifiable {
    case english = "en"
    case persian = "fa"
    case arabic = "ar"
    case indonesian = "id"
    case chinese = "zh-Hans"
    case turkish = "tr"
    case urdu = "ur"

    var id: String { rawValue }

    var nativeName: String {
        switch self {
        case .english: "English"
        case .persian: "فارسی"
        case .arabic: "العربية"
        case .indonesian: "Bahasa Indonesia"
        case .chinese: "简体中文"
        case .turkish: "Türkçe"
        case .urdu: "اردو"
        }
    }

    var isRTL: Bool { self == .persian || self == .arabic || self == .urdu }

    static var preferred: AppLanguage {
        let code = Locale.preferredLanguages.first?.lowercased() ?? "en"
        if code.hasPrefix("fa") { return .persian }
        if code.hasPrefix("ar") { return .arabic }
        if code.hasPrefix("id") { return .indonesian }
        if code.hasPrefix("zh") { return .chinese }
        if code.hasPrefix("tr") { return .turkish }
        if code.hasPrefix("ur") { return .urdu }
        return .english
    }
}

enum L10n {
    private static let strings: [String: [AppLanguage: String]] = [
        "home": [.english: "Home", .persian: "خانه", .arabic: "الرئيسية", .indonesian: "Beranda", .chinese: "首页", .turkish: "Ana Sayfa", .urdu: "ہوم"],
        "calls": [.english: "Calls", .persian: "تماس‌ها", .arabic: "المكالمات", .indonesian: "Panggilan", .chinese: "通话", .turkish: "Aramalar", .urdu: "کالز"],
        "call": [.english: "Call", .persian: "تماس", .arabic: "اتصال", .indonesian: "Telepon", .chinese: "拨打", .turkish: "Ara", .urdu: "کال"],
        "messages": [.english: "Messages", .persian: "پیام‌ها", .arabic: "الرسائل", .indonesian: "Pesan", .chinese: "信息", .turkish: "Mesajlar", .urdu: "پیغامات"],
        "contacts": [.english: "Contacts", .persian: "مخاطبان", .arabic: "جهات الاتصال", .indonesian: "Kontak", .chinese: "联系人", .turkish: "Kişiler", .urdu: "رابطے"],
        "settings": [.english: "Settings", .persian: "تنظیمات", .arabic: "الإعدادات", .indonesian: "Pengaturan", .chinese: "设置", .turkish: "Ayarlar", .urdu: "ترتیبات"],
        "greeting": [.english: "Your second phone,\nright here.", .persian: "گوشی دوم شما،\nهمین‌جا.", .arabic: "هاتفك الثاني،\nهنا معك.", .indonesian: "Ponsel kedua Anda,\ndi sini.", .chinese: "第二部手机，\n就在这里。", .turkish: "İkinci telefonunuz,\ntam burada.", .urdu: "آپ کا دوسرا فون،\nیہیں۔"],
        "heroSubtitle": [.english: "Calls, messages and contacts from your Android phone, together in one place.", .persian: "تماس‌ها، پیام‌ها و مخاطبان گوشی اندرویدی‌تان، همه در یک‌جا.", .arabic: "مكالمات ورسائل وجهات اتصال هاتف Android في مكان واحد.", .indonesian: "Panggilan, pesan, dan kontak Android Anda di satu tempat.", .chinese: "将 Android 手机上的通话、信息和联系人集中在一处。", .turkish: "Android telefonunuzdaki aramalar, mesajlar ve kişiler tek yerde.", .urdu: "اینڈرائیڈ کے کالز، پیغامات اور رابطے ایک جگہ۔"],
        "connectPhone": [.english: "Connect Android phone", .persian: "اتصال گوشی اندروید", .arabic: "ربط هاتف Android", .indonesian: "Hubungkan ponsel Android", .chinese: "连接 Android 手机", .turkish: "Android telefonu bağla", .urdu: "اینڈرائیڈ فون جوڑیں"],
        "connectSubtitle": [.english: "Scan the pairing QR code shown in the companion app.", .persian: "کد QR اتصال را در برنامه همراه اسکن کنید.", .arabic: "امسح رمز QR المعروض في التطبيق المرافق.", .indonesian: "Pindai kode QR di aplikasi pendamping.", .chinese: "扫描配套应用中显示的配对二维码。", .turkish: "Eşlikçi uygulamadaki QR kodunu tarayın.", .urdu: "ساتھی ایپ میں دکھایا گیا QR کوڈ اسکین کریں۔"],
        "trySample": [.english: "Try with a sample phone", .persian: "آزمایش با گوشی نمونه", .arabic: "جرّب هاتفًا تجريبيًا", .indonesian: "Coba ponsel contoh", .chinese: "试用示例手机", .turkish: "Örnek telefonla dene", .urdu: "نمونہ فون آزمائیں"],
        "sampleIntro": [.english: "Explore the app with sample calls, contacts and messages. Demo actions stay on this iPhone and never contact anyone.", .persian: "با تماس‌ها، مخاطبان و پیام‌های نمونه برنامه را ببینید. کارهای نمایشی فقط روی این آیفون می‌مانند.", .arabic: "استكشف التطبيق ببيانات تجريبية. تبقى إجراءات العرض على هذا iPhone ولا تتصل بأحد.", .indonesian: "Jelajahi dengan data contoh. Aksi demo hanya tersimpan di iPhone ini.", .chinese: "使用示例通话、联系人和信息体验应用。演示操作仅保留在此 iPhone。", .turkish: "Örnek verilerle keşfedin. Demo işlemleri yalnızca bu iPhone'da kalır.", .urdu: "نمونہ ڈیٹا کے ساتھ ایپ دیکھیں۔ ڈیمو کارروائیاں اسی آئی فون پر رہتی ہیں۔"],
        "demo": [.english: "SAMPLE MODE", .persian: "حالت نمونه", .arabic: "وضع تجريبي", .indonesian: "MODE CONTOH", .chinese: "示例模式", .turkish: "ÖRNEK MODU", .urdu: "نمونہ موڈ"],
        "demoOnly": [.english: "Demo only", .persian: "فقط نمایشی", .arabic: "للعرض فقط", .indonesian: "Hanya demo", .chinese: "仅供演示", .turkish: "Yalnızca demo", .urdu: "صرف ڈیمو"],
        "recentCalls": [.english: "Recent calls", .persian: "تماس‌های اخیر", .arabic: "المكالمات الأخيرة", .indonesian: "Panggilan terbaru", .chinese: "最近通话", .turkish: "Son aramalar", .urdu: "حالیہ کالز"],
        "recentMessages": [.english: "Recent messages", .persian: "پیام‌های اخیر", .arabic: "الرسائل الأخيرة", .indonesian: "Pesan terbaru", .chinese: "最近信息", .turkish: "Son mesajlar", .urdu: "حالیہ پیغامات"],
        "seeAll": [.english: "See all", .persian: "مشاهده همه", .arabic: "عرض الكل", .indonesian: "Lihat semua", .chinese: "查看全部", .turkish: "Tümünü gör", .urdu: "سب دیکھیں"],
        "paired": [.english: "Phone connected", .persian: "گوشی متصل است", .arabic: "الهاتف متصل", .indonesian: "Ponsel terhubung", .chinese: "手机已连接", .turkish: "Telefon bağlı", .urdu: "فون منسلک ہے"],
        "notConnected": [.english: "Not connected", .persian: "متصل نیست", .arabic: "غير متصل", .indonesian: "Tidak terhubung", .chinese: "未连接", .turkish: "Bağlı değil", .urdu: "منسلک نہیں"],
        "connected": [.english: "Secure connection established", .persian: "اتصال امن برقرار شد", .arabic: "تم إنشاء اتصال آمن", .indonesian: "Koneksi aman tersambung", .chinese: "已建立安全连接", .turkish: "Güvenli bağlantı kuruldu", .urdu: "محفوظ کنکشن قائم ہے"],
        "searching": [.english: "Looking for your Android phone…", .persian: "در حال پیدا کردن گوشی اندروید…", .arabic: "جارٍ البحث عن هاتف Android…", .indonesian: "Mencari ponsel Android…", .chinese: "正在查找 Android 手机…", .turkish: "Android telefonu aranıyor…", .urdu: "اینڈرائیڈ فون تلاش ہو رہا ہے…"],
        "connecting": [.english: "Connecting to your Android phone…", .persian: "در حال اتصال به گوشی اندروید…", .arabic: "جارٍ الاتصال بهاتف Android…", .indonesian: "Menghubungkan ke ponsel Android…", .chinese: "正在连接 Android 手机…", .turkish: "Android telefonunuza bağlanıyor…", .urdu: "اینڈرائیڈ فون سے جڑ رہا ہے…"],
        "securing": [.english: "Connected — securing the link…", .persian: "متصل شد — در حال امن‌سازی پیوند…", .arabic: "تم الاتصال — جارٍ تأمين الرابط…", .indonesian: "Terhubung — mengamankan koneksi…", .chinese: "已连接，正在保护链路…", .turkish: "Bağlandı — bağlantı güvenli hâle getiriliyor…", .urdu: "منسلک — کنکشن محفوظ ہو رہا ہے…"],
        "retrying": [.english: "Connection lost — reconnecting…", .persian: "اتصال قطع شد — در حال اتصال دوباره…", .arabic: "انقطع الاتصال — جارٍ إعادة الاتصال…", .indonesian: "Koneksi terputus — menyambungkan kembali…", .chinese: "连接已断开，正在重新连接…", .turkish: "Bağlantı kesildi — yeniden bağlanıyor…", .urdu: "کنکشن ختم — دوبارہ جڑ رہا ہے…"],
        "scanQR": [.english: "Scan pairing code", .persian: "اسکن کد اتصال", .arabic: "امسح رمز الاقتران", .indonesian: "Pindai kode pasangan", .chinese: "扫描配对码", .turkish: "Eşleştirme kodunu tara", .urdu: "پیئرنگ کوڈ اسکین کریں"],
        "pairingInstructions": [.english: "On your Android phone, open the companion app and show its pairing QR code.", .persian: "در گوشی اندروید، برنامه همراه را باز و QR اتصال را نمایش دهید.", .arabic: "افتح التطبيق المرافق على هاتف Android واعرض رمز QR.", .indonesian: "Buka aplikasi pendamping di Android dan tampilkan kode QR.", .chinese: "在 Android 手机上打开配套应用并显示配对二维码。", .turkish: "Android'de eşlikçi uygulamayı açıp QR kodunu gösterin.", .urdu: "اینڈرائیڈ پر ساتھی ایپ کھولیں اور QR کوڈ دکھائیں。"],
        "pairingCode": [.english: "Pairing code", .persian: "کد اتصال", .arabic: "رمز الاقتران", .indonesian: "Kode pasangan", .chinese: "配对码", .turkish: "Eşleştirme kodu", .urdu: "پیئرنگ کوڈ"],
        "pastePairingCode": [.english: "Paste code or pairing link", .persian: "کد یا پیوند اتصال را وارد کنید", .arabic: "ألصق الرمز أو رابط الاقتران", .indonesian: "Tempel kode atau tautan pasangan", .chinese: "粘贴配对码或链接", .turkish: "Kodu veya eşleştirme bağlantısını yapıştırın", .urdu: "کوڈ یا پیئرنگ لنک پیسٹ کریں"],
        "invalidPairingCode": [.english: "This QR code is not a supported phone-bridge pairing code.", .persian: "این کد QR برای اتصال پشتیبانی نمی‌شود.", .arabic: "رمز QR هذا غير مدعوم للاقتران.", .indonesian: "Kode QR ini bukan kode pasangan yang didukung.", .chinese: "此二维码不是受支持的配对码。", .turkish: "Bu QR kodu desteklenen bir eşleştirme kodu değil.", .urdu: "یہ QR کوڈ معاون پیئرنگ کوڈ نہیں ہے۔"],
        "callOnAndroid": [.english: "The call was started on Android; call audio stays on that phone.", .persian: "تماس روی اندروید آغاز شد؛ صدای تماس از همان گوشی پخش می‌شود.", .arabic: "بدأ الاتصال على Android؛ يبقى الصوت على ذلك الهاتف.", .indonesian: "Panggilan dimulai di Android; audionya tetap di ponsel tersebut.", .chinese: "已在 Android 上拨出；通话音频仍在该手机上。", .turkish: "Arama Android'de başlatıldı; ses o telefonda kalır.", .urdu: "کال Android پر شروع ہوئی؛ آڈیو اسی فون پر رہے گی۔"],
        "consentTitle": [.english: "Allow data sync?", .persian: "همگام‌سازی داده‌ها مجاز است؟", .arabic: "السماح بمزامنة البيانات؟", .indonesian: "Izinkan sinkronisasi data?", .chinese: "允许同步数据吗？", .turkish: "Veri eşitlemesine izin verilsin mi?", .urdu: "ڈیٹا سنک کی اجازت دیں؟"],
        "consentBody": [.english: "After you approve, contacts, recent calls and SMS conversations are copied directly from your Android phone over an encrypted Bluetooth connection. Nothing is uploaded to a server.", .persian: "پس از تأیید، مخاطبان، تماس‌های اخیر و پیامک‌ها با اتصال بلوتوث رمزگذاری‌شده مستقیماً کپی می‌شوند؛ داده‌ای به سرور ارسال نمی‌شود.", .arabic: "بعد موافقتك، تُنسخ جهات الاتصال والمكالمات والرسائل مباشرة عبر Bluetooth مشفّر. لا تُرفع البيانات إلى خادم.", .indonesian: "Setelah disetujui, kontak, panggilan, dan SMS disalin langsung lewat Bluetooth terenkripsi. Data tidak diunggah ke server.", .chinese: "批准后，联系人、近期通话和短信将通过加密蓝牙直接复制，不会上传到服务器。", .turkish: "Onayınızla kişiler, son aramalar ve SMS'ler şifreli Bluetooth üzerinden doğrudan kopyalanır. Sunucuya yüklenmez.", .urdu: "منظوری کے بعد رابطے، کالز اور SMS محفوظ Bluetooth کے ذریعے براہ راست نقل ہوں گے؛ سرور پر اپ لوڈ نہیں ہوں گے۔"],
        "allowSync": [.english: "Allow and connect", .persian: "اجازه و اتصال", .arabic: "السماح والاتصال", .indonesian: "Izinkan dan hubungkan", .chinese: "允许并连接", .turkish: "İzin ver ve bağlan", .urdu: "اجازت دے کر جوڑیں"],
        "cancel": [.english: "Cancel", .persian: "لغو", .arabic: "إلغاء", .indonesian: "Batal", .chinese: "取消", .turkish: "İptal", .urdu: "منسوخ"],
        "emptyCalls": [.english: "No calls yet", .persian: "هنوز تماسی نیست", .arabic: "لا توجد مكالمات بعد", .indonesian: "Belum ada panggilan", .chinese: "暂无通话", .turkish: "Henüz arama yok", .urdu: "ابھی کوئی کال نہیں"],
        "emptyMessages": [.english: "No messages yet", .persian: "هنوز پیامی نیست", .arabic: "لا توجد رسائل بعد", .indonesian: "Belum ada pesan", .chinese: "暂无信息", .turkish: "Henüz mesaj yok", .urdu: "ابھی کوئی پیغام نہیں"],
        "emptyContacts": [.english: "No contacts yet", .persian: "هنوز مخاطبی نیست", .arabic: "لا توجد جهات اتصال بعد", .indonesian: "Belum ada kontak", .chinese: "暂无联系人", .turkish: "Henüz kişi yok", .urdu: "ابھی کوئی رابطہ نہیں"],
        "emptyHint": [.english: "Connect your Android phone or explore with sample data.", .persian: "گوشی اندروید را متصل کنید یا داده نمونه را ببینید.", .arabic: "اربط هاتف Android أو استكشف البيانات التجريبية.", .indonesian: "Hubungkan Android atau jelajahi data contoh.", .chinese: "连接 Android 手机，或使用示例数据体验。", .turkish: "Android'i bağlayın veya örnek verileri keşfedin.", .urdu: "اینڈرائیڈ جوڑیں یا نمونہ ڈیٹا دیکھیں۔"],
        "search": [.english: "Search", .persian: "جستجو", .arabic: "بحث", .indonesian: "Cari", .chinese: "搜索", .turkish: "Ara", .urdu: "تلاش"],
        "messagePlaceholder": [.english: "Text message", .persian: "پیام متنی", .arabic: "رسالة نصية", .indonesian: "Pesan teks", .chinese: "短信", .turkish: "Metin mesajı", .urdu: "متنی پیغام"],
        "send": [.english: "Send", .persian: "ارسال", .arabic: "إرسال", .indonesian: "Kirim", .chinese: "发送", .turkish: "Gönder", .urdu: "بھیجیں"],
        "chooseSIM": [.english: "Choose SIM", .persian: "انتخاب سیم‌کارت", .arabic: "اختر SIM", .indonesian: "Pilih SIM", .chinese: "选择 SIM 卡", .turkish: "SIM seç", .urdu: "سم منتخب کریں"],
        "defaultSIM": [.english: "Default SIM for this conversation", .persian: "سیم‌کارت پیش‌فرض این گفتگو", .arabic: "SIM الافتراضية لهذه المحادثة", .indonesian: "SIM default untuk percakapan ini", .chinese: "此对话的默认 SIM 卡", .turkish: "Bu konuşmanın varsayılan SIM'i", .urdu: "اس گفتگو کے لیے ڈیفالٹ سم"],
        "privacy": [.english: "Privacy & data", .persian: "حریم خصوصی و داده", .arabic: "الخصوصية والبيانات", .indonesian: "Privasi & data", .chinese: "隐私与数据", .turkish: "Gizlilik ve veriler", .urdu: "رازداری اور ڈیٹا"],
        "privacyDetail": [.english: "Your phones connect directly. Message and contact copies remain on this iPhone until you remove them.", .persian: "دو گوشی مستقیم متصل می‌شوند. نسخه مخاطبان و پیام‌ها تا زمان حذف روی این آیفون می‌ماند.", .arabic: "يتصل الهاتفان مباشرة. تبقى نسخ الرسائل وجهات الاتصال على هذا iPhone حتى حذفها.", .indonesian: "Ponsel terhubung langsung. Salinan pesan dan kontak tetap di iPhone ini sampai dihapus.", .chinese: "两部手机直接连接。信息和联系人副本会留在此 iPhone，直到您删除。", .turkish: "Telefonlar doğrudan bağlanır. Mesaj ve kişi kopyaları silinene kadar bu iPhone'da kalır.", .urdu: "فون براہ راست جڑتے ہیں۔ پیغامات اور رابطوں کی کاپیاں حذف ہونے تک اسی آئی فون پر رہتی ہیں۔"],
        "deleteCopies": [.english: "Delete copied data", .persian: "حذف داده‌های کپی‌شده", .arabic: "حذف البيانات المنسوخة", .indonesian: "Hapus data salinan", .chinese: "删除复制的数据", .turkish: "Kopyalanan verileri sil", .urdu: "کاپی شدہ ڈیٹا حذف کریں"],
        "deleteConfirm": [.english: "Delete all copied contacts, calls and messages from this iPhone? This cannot be undone.", .persian: "همه مخاطبان، تماس‌ها و پیام‌های کپی‌شده از این آیفون حذف شوند؟ این کار برگشت‌پذیر نیست.", .arabic: "حذف كل جهات الاتصال والمكالمات والرسائل المنسوخة من هذا iPhone؟ لا يمكن التراجع.", .indonesian: "Hapus semua kontak, panggilan, dan pesan salinan dari iPhone ini? Tindakan ini tidak dapat dibatalkan.", .chinese: "从此 iPhone 删除所有复制的联系人、通话和信息？此操作无法撤销。", .turkish: "Kopyalanan tüm kişi, arama ve mesajlar bu iPhone'dan silinsin mi? Geri alınamaz.", .urdu: "اس آئی فون سے تمام نقل شدہ رابطے، کالز اور پیغامات حذف کریں؟ یہ واپس نہیں ہو سکتا۔"],
        "delete": [.english: "Delete", .persian: "حذف", .arabic: "حذف", .indonesian: "Hapus", .chinese: "删除", .turkish: "Sil", .urdu: "حذف کریں"],
        "language": [.english: "Language", .persian: "زبان", .arabic: "اللغة", .indonesian: "Bahasa", .chinese: "语言", .turkish: "Dil", .urdu: "زبان"],
        "connection": [.english: "Connection", .persian: "اتصال", .arabic: "الاتصال", .indonesian: "Koneksi", .chinese: "连接", .turkish: "Bağlantı", .urdu: "کنکشن"],
        "directEncrypted": [.english: "Direct & encrypted", .persian: "مستقیم و رمزگذاری‌شده", .arabic: "مباشر ومشفّر", .indonesian: "Langsung & terenkripsi", .chinese: "直接加密", .turkish: "Doğrudan ve şifreli", .urdu: "براہ راست اور محفوظ"],
        "noServer": [.english: "No account or relay server", .persian: "بدون حساب یا سرور واسط", .arabic: "بلا حساب أو خادم وسيط", .indonesian: "Tanpa akun atau server perantara", .chinese: "无需账户或中继服务器", .turkish: "Hesap veya aktarma sunucusu yok", .urdu: "اکاؤنٹ یا ریلے سرور نہیں"],
        "callAudio": [.english: "Call audio", .persian: "صدای تماس", .arabic: "صوت المكالمة", .indonesian: "Audio panggilan", .chinese: "通话音频", .turkish: "Arama sesi", .urdu: "کال آڈیو"],
        "audioUnavailable": [.english: "Live cellular call audio depends on the Android phone's supported audio route. This connection does not claim audio is working until the companion confirms it.", .persian: "صدای زنده تماس به مسیر صوتی پشتیبانی‌شده در اندروید بستگی دارد. تا تأیید برنامه همراه، کارکرد صدا قطعی نیست.", .arabic: "يعتمد صوت المكالمة على مسار الصوت المدعوم في Android. لن نعرضه كعامل حتى يؤكده التطبيق المرافق.", .indonesian: "Audio panggilan bergantung pada rute audio Android. Aplikasi tidak menganggap audio aktif sebelum dikonfirmasi.", .chinese: "实时蜂窝通话音频取决于 Android 支持的音频路由。配套应用确认前不会显示为可用。", .turkish: "Canlı arama sesi Android'in desteklediği ses yoluna bağlıdır. Eşlikçi onaylamadan çalışıyor gösterilmez.", .urdu: "لائیو کال آڈیو Android کے آڈیو روٹ پر منحصر ہے۔ ساتھی ایپ کی تصدیق تک اسے فعال نہیں دکھایا جائے گا۔"],
        "audioSupported": [.english: "Android reports audio routing available", .persian: "اندروید مسیر صوتی را پشتیبانی می‌کند", .arabic: "أفاد Android بتوفر مسار الصوت", .indonesian: "Android melaporkan rute audio tersedia", .chinese: "Android 报告音频路由可用", .turkish: "Android ses yönlendirmesini destekliyor", .urdu: "Android نے آڈیو روٹ دستیاب بتایا"],
        "audioTwoWay": [.english: "Call audio in both directions", .persian: "صدای تماس در هر دو جهت", .arabic: "صوت المكالمة في الاتجاهين", .indonesian: "Audio panggilan dua arah", .chinese: "双向通话音频", .turkish: "İki yönlü arama sesi", .urdu: "کال آڈیو دونوں طرف"],
        "audioListenOnly": [.english: "You hear the caller here — talk on the Android phone", .persian: "صدای مخاطب را اینجا می‌شنوید — صحبت با گوشی اندروید", .arabic: "تسمع المتصل هنا — تحدّث عبر هاتف Android", .indonesian: "Anda mendengar lawan bicara di sini — bicara lewat Android", .chinese: "在此听到对方——请用 Android 手机说话", .turkish: "Karşı tarafı burada duyarsınız — Android'den konuşun", .urdu: "مخاطب یہاں سنیں — بات Android فون سے کریں"],
        "audioLiveNow": [.english: "Call audio is playing on this iPhone now", .persian: "صدای تماس همین حالا روی این آیفون پخش می‌شود", .arabic: "صوت المكالمة يُبث الآن على هذا iPhone", .indonesian: "Audio panggilan sedang diputar di iPhone ini", .chinese: "通话音频正在此 iPhone 播放", .turkish: "Arama sesi şu anda bu iPhone'da çalıyor", .urdu: "کال آڈیو ابھی اس آئی فون پر چل رہی ہے"],
        "microphoneNeeded": [.english: "Microphone access is needed to send your voice into the call. You can still hear the caller.", .persian: "برای ارسال صدای شما به تماس، دسترسی میکروفون لازم است. صدای مخاطب را همچنان می‌شنوید.", .arabic: "يلزم الوصول إلى الميكروفون لإرسال صوتك إلى المكالمة. ما زال بإمكانك سماع المتصل.", .indonesian: "Akses mikrofon diperlukan untuk mengirim suara Anda ke panggilan. Anda tetap bisa mendengar lawan bicara.", .chinese: "将您的声音送入通话需要麦克风权限。您仍可听到对方。", .turkish: "Sesinizi aramaya göndermek için mikrofon erişimi gerekir. Karşı tarafı duymaya devam edersiniz.", .urdu: "آپ کی آواز کال میں بھیجنے کے لیے مائیک کی اجازت درکار ہے۔ مخاطب پھر بھی سنائی دیں گے۔"],
        "audioNotSupported": [.english: "Audio routing is not available on this Android phone", .persian: "مسیر صوتی در این گوشی اندروید در دسترس نیست", .arabic: "مسار الصوت غير متاح على هاتف Android هذا", .indonesian: "Rute audio tidak tersedia di Android ini", .chinese: "此 Android 手机不支持音频路由", .turkish: "Bu Android telefonda ses yönlendirme yok", .urdu: "اس Android فون پر آڈیو روٹنگ دستیاب نہیں"],
        "audioReport": [.english: "Report call audio", .persian: "گزارش کیفیت صدا", .arabic: "الإبلاغ عن صوت المكالمة", .indonesian: "Laporkan audio panggilan", .chinese: "反馈通话音频", .turkish: "Arama sesini bildir", .urdu: "کال آڈیو کی اطلاع"],
        "audioGood": [.english: "Audio worked", .persian: "صدا درست بود", .arabic: "الصوت يعمل", .indonesian: "Audio berfungsi", .chinese: "音频正常", .turkish: "Ses çalıştı", .urdu: "آڈیو ٹھیک تھی"],
        "audioPoor": [.english: "Audio problem", .persian: "مشکل صدا", .arabic: "مشكلة في الصوت", .indonesian: "Masalah audio", .chinese: "音频有问题", .turkish: "Ses sorunu", .urdu: "آڈیو مسئلہ"],
        "disconnect": [.english: "Forget phone", .persian: "فراموش کردن گوشی", .arabic: "إزالة الهاتف", .indonesian: "Lupakan ponsel", .chinese: "忘记手机", .turkish: "Telefonu unut", .urdu: "فون بھول جائیں"],
        "disconnectConfirm": [.english: "Forget the paired phone and remove all copied data from this iPhone?", .persian: "گوشی جفت‌شده و همه داده‌های کپی‌شده از این آیفون حذف شوند؟", .arabic: "إزالة الهاتف المقترن وحذف البيانات المنسوخة من هذا iPhone؟", .indonesian: "Lupakan ponsel yang dipasangkan dan hapus data salinan dari iPhone?", .chinese: "忘记已配对手机并删除此 iPhone 上复制的数据？", .turkish: "Eşleştirilmiş telefon ve kopyalanan veriler kaldırılsın mı?", .urdu: "جوڑا گیا فون اور نقل شدہ ڈیٹا ہٹا دیں؟"],
        "connectBeforeSending": [.english: "Connect your Android phone to send this message.", .persian: "برای ارسال پیام، گوشی اندروید را متصل کنید.", .arabic: "اربط هاتف Android لإرسال هذه الرسالة.", .indonesian: "Hubungkan Android untuk mengirim pesan ini.", .chinese: "连接 Android 手机以发送此信息。", .turkish: "Mesajı göndermek için Android telefonunuzu bağlayın.", .urdu: "پیغام بھیجنے کے لیے Android فون جوڑیں۔"],
        "connectBeforeCalling": [.english: "Connect your Android phone to place this call.", .persian: "برای تماس، گوشی اندروید را متصل کنید.", .arabic: "اربط هاتف Android لإجراء المكالمة.", .indonesian: "Hubungkan Android untuk melakukan panggilan.", .chinese: "连接 Android 手机以拨打电话。", .turkish: "Arama yapmak için Android telefonunuzu bağlayın.", .urdu: "کال کے لیے Android فون جوڑیں۔"],
        "demoCallNotice": [.english: "This is a sample call. Connect an Android phone to place a real call.", .persian: "این تماس نمایشی است. برای تماس واقعی گوشی اندروید را متصل کنید.", .arabic: "هذه مكالمة تجريبية. اربط هاتف Android لإجراء مكالمة حقيقية.", .indonesian: "Ini panggilan contoh. Hubungkan Android untuk menelepon sungguhan.", .chinese: "这是示例通话。连接 Android 手机后才能拨打真实电话。", .turkish: "Bu örnek aramadır. Gerçek arama için Android'i bağlayın.", .urdu: "یہ نمونہ کال ہے۔ حقیقی کال کے لیے Android جوڑیں۔"],
        "incomingCall": [.english: "Incoming call", .persian: "تماس ورودی", .arabic: "مكالمة واردة", .indonesian: "Panggilan masuk", .chinese: "来电", .turkish: "Gelen arama", .urdu: "آنے والی کال"],
        "unknownCaller": [.english: "Unknown caller", .persian: "تماس‌گیرنده ناشناس", .arabic: "متصل غير معروف", .indonesian: "Penelepon tak dikenal", .chinese: "未知来电", .turkish: "Bilinmeyen arayan", .urdu: "نامعلوم کالر"],
        "diagnostics": [.english: "Connection diagnostics", .persian: "عیب‌یابی اتصال", .arabic: "تشخيص الاتصال", .indonesian: "Diagnostik koneksi", .chinese: "连接诊断", .turkish: "Bağlantı tanılama", .urdu: "کنکشن تشخیص"],
        "reconnectTone": [.english: "A short tone will sound if Bluetooth reconnects during a call.", .persian: "اگر بلوتوث هنگام تماس دوباره متصل شود، صدای کوتاهی پخش می‌شود.", .arabic: "يصدر تنبيه قصير عند إعادة اتصال Bluetooth أثناء المكالمة.", .indonesian: "Nada singkat berbunyi saat Bluetooth tersambung kembali saat menelepon.", .chinese: "通话期间蓝牙重新连接时会播放短提示音。", .turkish: "Arama sırasında Bluetooth yeniden bağlanırsa kısa bir ses duyulur.", .urdu: "کال کے دوران Bluetooth دوبارہ جڑنے پر مختصر آواز آئے گی۔"],
        "permissionNeeded": [.english: "Camera access is needed to scan the pairing code.", .persian: "برای اسکن کد اتصال، دسترسی دوربین لازم است.", .arabic: "يلزم الوصول إلى الكاميرا لمسح رمز الاقتران.", .indonesian: "Akses kamera diperlukan untuk memindai kode pasangan.", .chinese: "扫描配对码需要相机权限。", .turkish: "Eşleştirme kodunu taramak için kamera erişimi gerekir.", .urdu: "پیئرنگ کوڈ اسکین کرنے کے لیے کیمرے کی اجازت درکار ہے۔"],
        "openSettings": [.english: "Open Settings", .persian: "باز کردن تنظیمات", .arabic: "فتح الإعدادات", .indonesian: "Buka Pengaturan", .chinese: "打开设置", .turkish: "Ayarları Aç", .urdu: "ترتیبات کھولیں"],
        "ok": [.english: "OK", .persian: "باشه", .arabic: "حسنًا", .indonesian: "OK", .chinese: "好", .turkish: "Tamam", .urdu: "ٹھیک ہے"],
        "appName": [.english: "Second Phone Bridge", .persian: "پل گوشی دوم", .arabic: "جسر الهاتف الثاني", .indonesian: "Jembatan Ponsel Kedua", .chinese: "第二手机桥接", .turkish: "İkinci Telefon Köprüsü", .urdu: "دوسرے فون کا رابطہ"],
        "emptyTitle": [.english: "Bring your second phone closer", .persian: "گوشی دوم را نزدیک کنید", .arabic: "قرّب هاتفك الثاني", .indonesian: "Dekatkan ponsel kedua", .chinese: "让第二部手机靠近", .turkish: "İkinci telefonunuzu yaklaştırın", .urdu: "دوسرا فون قریب لائیں"]
    ]

    static func text(_ key: String, language: AppLanguage) -> String {
        strings[key]?[language] ?? strings[key]?[.english] ?? key
    }

    static func connectionStatus(_ value: String, language: AppLanguage) -> String {
        let status = value.lowercased()
        if status.contains("looking for") || status.contains("searching for") { return text("searching", language: language) }
        if status.contains("connecting to") { return text("connecting", language: language) }
        if status.contains("securing") { return text("securing", language: language) }
        if status.contains("secure connection established") { return text("connected", language: language) }
        if status.contains("call started on android") { return text("callOnAndroid", language: language) }
        if status.contains("connection lost") || status.contains("reconnecting") { return text("retrying", language: language) }
        if status.contains("disconnected") || status.contains("not connected") || status.contains("bluetooth is off") { return text("notConnected", language: language) }
        return value
    }
}
