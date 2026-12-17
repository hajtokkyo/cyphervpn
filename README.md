<p align="center"><img src="logo.png" width="160" alt="Cypher Vpn"></p>

# Cypher Vpn — سایفر

**فیلترشکن اندروید، رایگان و ساده: یک لمس تا اتصال.**

سایفر برای شبکه‌هایی ساخته شده که دسترسی آزاد به اینترنت در آن‌ها محدود
است. لازم نیست سرور وارد کنید، حساب بسازید یا با تنظیمات پیچیده درگیر
شوید؛ برنامه را باز می‌کنید، دکمهٔ اتصال را می‌زنید و وصل می‌شوید.

## دانلود

آخرین نسخه همیشه در صفحهٔ
[**Releases**](https://github.com/hajtokkyo/cyphervpn/releases/latest)
قرار دارد. نسخهٔ فعلی **۱٫۵٫۰** است:

| فایل | مناسب برای |
| --- | --- |
| [Cypher-1.5.0-arm64-v8a.apk](https://github.com/hajtokkyo/cyphervpn/releases/download/v1.5.0/Cypher-1.5.0-arm64-v8a.apk) | بیشتر گوشی‌های امروزی (پیشنهاد ما) |
| [Cypher-1.5.0-armeabi-v7a.apk](https://github.com/hajtokkyo/cyphervpn/releases/download/v1.5.0/Cypher-1.5.0-armeabi-v7a.apk) | گوشی‌های قدیمی‌تر ۳۲ بیتی |
| [Cypher-1.5.0-x86_64.apk](https://github.com/hajtokkyo/cyphervpn/releases/download/v1.5.0/Cypher-1.5.0-x86_64.apk) | شبیه‌ساز و کروم‌بوک |
| [Cypher-1.5.0-universal.apk](https://github.com/hajtokkyo/cyphervpn/releases/download/v1.5.0/Cypher-1.5.0-universal.apk) | همهٔ گوشی‌ها (حجم بیشتر) |

- نیازمند **اندروید ۱۰ یا بالاتر**
- رایگان، بدون نیاز به ساخت حساب
- روی نسخهٔ قبلی سایفر نصب می‌شود؛ نیازی به حذف نسخهٔ قبلی نیست
- این نسخه اجباری نیست؛ اگر با نسخهٔ قبلی راحت هستید، هر وقت خواستید
  به‌روزرسانی کنید

> اگر اندروید هنگام نصب هشدار «نصب از منبع ناشناخته» نشان داد، چون
> برنامه مستقیم از همین صفحه دانلود شده، اجازهٔ نصب را برای مرورگر یا
> فایل‌منیجرتان فعال کنید و دوباره روی فایل بزنید.

> **نمی‌دانید کدام فایل را دانلود کنید؟** اگر گوشی‌تان از سال‌های اخیر
> است، فایل **arm64-v8a** را بگیرید. اگر مطمئن نیستید، فایل
> **universal** روی همهٔ گوشی‌ها نصب می‌شود، فقط حجمش بیشتر است.
> فایل armeabi-v7a برای گوشی‌های قدیمی‌تر ۳۲ بیتی است و اگر روی گوشی
> جدید نصب نشد، همان universal را امتحان کنید.
>
> نسخه‌های جدید و اطلاع‌رسانی‌ها در کانال تلگرام سایفر منتشر می‌شود:
> **[@cyphervpnss](https://t.me/cyphervpnss)**

## شروع سریع

1. فایل مناسب گوشی‌تان را دانلود و نصب کنید.
2. سایفر را باز کنید و دکمهٔ **اتصال** را بزنید.
3. بار اول، اندروید اجازهٔ ساخت اتصال VPN می‌خواهد؛ تأییدش کنید.
4. وقتی وضعیت «متصل» شد و کشور خروجی روی کرهٔ زمین مشخص شد، اتصال
   برقرار است. برای قطع، دوباره همان دکمه را بزنید.

همین. بقیهٔ گزینه‌ها برای وقتی است که خودتان بخواهید چیزی را تغییر دهید.

## امکانات

- **اتصال یک‌لمسی** — بدون وارد کردن سرور و بدون درگیری با تنظیمات سخت.
- **انتخاب کشور خروجی** — حالت «خودکار» بهترین مسیر را خودش پیدا می‌کند؛
  اگر کشور خاصی می‌خواهید، از منوی «کشور خروجی» در صفحهٔ اصلی انتخابش
  کنید. کشور فقط وقتی نمایش داده می‌شود که ترافیک واقعاً از تونل گذشته و
  خروجی تأیید شده باشد؛ اگر کشور انتخابی وصل نشود، برنامه روشن و واضح
  خطا می‌دهد و «اتصال با خودکار» را پیشنهاد می‌کند — بی‌صدا به کشور
  دیگری نمی‌رود.
- **اتصال خودکار یا دستی** — در حالت «خودکار» اول مسیری امتحان می‌شود که
  خودتان انتخاب می‌کنید (اول **Aether** آبی یا اول **سرورهای ارسالی**
  صورتی) و اگر نشد، برنامه با اعلام شفاف سراغ مسیر دوم می‌رود. در حالت
  «دستی» فقط از مسیری وصل می‌شود که خودتان انتخاب می‌کنید. هر مسیر
  تنظیمات و انتخاب خودش را جداگانه به یاد می‌سپارد.
- **گزینه‌های Psiphon و Tor** — در هر دو حالت در دسترس‌اند. برای
  شبکه‌های سخت‌تر می‌توانید پیش از اتصال یکی از این دو را فعال کنید تا
  ترافیک بعد از اتصال اصلی از آن هم عبور کند. ممکن است سرعت را کمتر
  کند؛ وقتی لازم نیست خاموششان بگذارید.
- **کانفیگ خروجی** — اگر کانفیگ خودتان را دارید، می‌توانید آن را در
  برنامه بچسبانید تا در انتهای زنجیرهٔ اتصال قرار بگیرد؛ مثل Psiphon و
  Tor، فقط یکی از این سه هم‌زمان فعال است. کانفیگ شما فقط روی گوشی
  خودتان می‌ماند و جایی ارسال نمی‌شود؛ اگر کار نکند، برنامه خطای واضح
  می‌دهد و بی‌صدا بدون آن وصل نمی‌شود.
- **کلید قطع اضطراری (Kill Switch)** — اگر اتصال وسط کار قطع شود،
  اینترنت تا برقراری دوبارهٔ تونل بسته می‌ماند تا ترافیک‌تان بی‌حفاظ
  رد نشود.
- **حالت سرورها** — سرورهای آماده با نام و پرچم کشورشان در برنامه دیده
  و با یک انتخاب وصل می‌شوند. کنار هر سرور **پینگ واقعی** همان لحظه
  نمایش داده می‌شود (سرور بی‌پاسخ با «بدون پاسخ» مشخص است) و با دکمهٔ
  **«تست پینگ»** هر وقت خواستید دوباره اندازه‌گیری می‌شود. گزینهٔ
  **«اتصال خودکار»** هم خودش کم‌پینگ‌ترین سرور سالم را انتخاب و وصل
  می‌کند؛ اگر آن سرور وسط اتصال جواب نداد، با پیام واضح سراغ سرور بعدی
  می‌رود. با دکمهٔ «به‌روزرسانی سرورها» فهرست را تازه کنید و نتیجه را
  همان‌جا ببینید.
- **پروکسی هر برنامه** — انتخاب کنید کدام برنامه‌ها از تونل رد شوند و
  کدام مستقیم وصل شوند؛ تغییرش همان لحظه اعمال می‌شود.
- **انتخاب SNI با پینگ واقعی** — در تنظیمات، کنار هر گزینه پینگ واقعی
  همان لحظه را می‌بینید؛ حالت خودکار هم در دسترس است.
- **بررسی آپدیت دستی** — در تنظیمات با دکمهٔ «بررسی آپدیت»؛ برنامه
  خودش در پس‌زمینه چیزی دانلود یا نصب نمی‌کند.
- **لاگ اتصال** — اگر اتصالی برقرار نشد، لاگ واقعی همان تلاش در
  تنظیمات در دسترس است تا علت معلوم باشد، نه حدس.
- **مسدودسازی تبلیغات** — از تنظیمات روشن و خاموش می‌شود. تبلیغ بیشتر
  سایت‌ها و برنامه‌ها قطع می‌شود؛ یوتیوب و اینستاگرام فقط کمتر می‌شود،
  چون تبلیغشان از همان سرورهای خودشان می‌آید.
- **انتخاب DNS** — گوگل، کلودفلر، AdGuard، Quad9 یا دستی.
- **مسیریابی ساده و پیشرفته** — سایت‌های ایرانی و شبکهٔ محلی با یک
  سوییچ مستقیم می‌شوند و برای دامنه و IP هم می‌توانید قانون بنویسید.
- **حالت فقط پروکسی** — برای وقتی نمی‌خواهید VPN کل گوشی روشن شود.
- **مجموع مصرف** — روی صفحهٔ خانه و در تنظیمات، از شمارنده‌های واقعی
  تونل.
- **زبان‌ها** — فارسی، انگلیسی، چینی، روسی و عربی.

## ظاهر برنامه

ظاهر برنامه نیتیو اندروید (Material 3) با فونت وزیرمتن است، فقط عمودی
کار می‌کند و خودش را با اندازه و فونت هر دستگاه سازگار می‌کند. تم روز،
شب و خودکار با دکمهٔ خورشید و ماه بالای صفحهٔ خانه عوض می‌شود. کرهٔ زمین
ساده است: تا وقتی اتصال تأیید نشده خنثی می‌ماند و بعد از تأیید واقعی
ترافیک، قاره‌ها سبز و کشور خروجی آبی می‌شود. سرعت، حجم ترافیک و پینگ
نمایش‌داده‌شده آمار واقعی همان اتصال است؛ عدد ساختگی یا شهر حدسی در
برنامه نیست.

## اگر وصل نشد

1. اول «اتصال با خودکار» را امتحان کنید؛ بیشتر وقت‌ها همین کافی است.
2. کشور خروجی دیگری انتخاب کنید.
3. در تنظیمات، SNI دیگری با پینگ کمتر برگزینید.
4. در شبکه‌های خیلی محدود، Psiphon یا Tor را فعال کنید و دوباره وصل
   شوید.
5. اگر باز هم نشد، لاگ اتصال در تنظیمات علت را نشان می‌دهد.

سرعت و پایداری به شبکهٔ شما، کشور خروجی و شرایط لحظه بستگی دارد؛
سایفر سرعت یا کشور خاصی را وعده نمی‌دهد — هرچه در برنامه می‌بینید،
همان چیزی است که واقعاً اتفاق افتاده.

---

## English

**Cypher is a free Android VPN for censored networks: one tap to
connect.** No account, no servers to enter, no complicated settings —
open the app, tap connect, and you are on.

### Download

The latest version is always on the
[**Releases**](https://github.com/hajtokkyo/cyphervpn/releases/latest)
page. Current version: **1.5.0**.

| File | For |
| --- | --- |
| [Cypher-1.5.0-arm64-v8a.apk](https://github.com/hajtokkyo/cyphervpn/releases/download/v1.5.0/Cypher-1.5.0-arm64-v8a.apk) | Most modern phones (recommended) |
| [Cypher-1.5.0-armeabi-v7a.apk](https://github.com/hajtokkyo/cyphervpn/releases/download/v1.5.0/Cypher-1.5.0-armeabi-v7a.apk) | Older 32-bit phones |
| [Cypher-1.5.0-x86_64.apk](https://github.com/hajtokkyo/cyphervpn/releases/download/v1.5.0/Cypher-1.5.0-x86_64.apk) | Emulators and Chromebooks |
| [Cypher-1.5.0-universal.apk](https://github.com/hajtokkyo/cyphervpn/releases/download/v1.5.0/Cypher-1.5.0-universal.apk) | All phones (larger download) |

Requires **Android 10 or newer**. Free, no account needed, and installs
over the previous version — no need to uninstall first. If Android warns
about installing from an unknown source, allow installs for your browser
or file manager and tap the file again.

> **Not sure which file to download?** For most recent phones, take
> **arm64-v8a**. If you are unsure, **universal** installs on every
> phone, it is just a larger download. armeabi-v7a is for older 32-bit
> phones; if it does not install on a newer phone, try universal.
>
> New releases are announced on the Cypher Telegram channel:
> **[@cyphervpnss](https://t.me/cyphervpnss)**

### Features

- **One-tap connection** with an **exit-country choice**: leave it on
  Auto, or pick a country from the home screen. The exit country is shown
  only after real traffic has passed and the exit is verified; if your
  chosen country cannot connect, the app says so clearly and offers
  "connect with Auto" instead of silently exiting elsewhere.
- **Automatic or manual connection**: automatic tries your chosen
  first path (**Aether** blue or **sent servers** pink) and, if it
  fails, clearly moves to the other path. Manual connects only
  through the path you pick. Each path remembers its own settings.
- **Psiphon and Tor options** in both modes, for harsher networks,
  selectable before connecting (they can reduce speed; leave them off
  when not needed).
- **Exit config**: paste your own config and it sits at the end of the
  connection chain, like Psiphon/Tor — only one of the three is active
  at a time. Your config stays on your phone only and is never sent
  anywhere; if it does not work, the app shows a clear error instead of
  silently connecting without it.
- **Kill switch**: if the tunnel drops, traffic stays blocked until it
  is back.
- **Servers mode**: ready-made servers listed by name with their country
  flag, one tap to connect. Each server shows its **real ping** (an
  unreachable server is marked as such), the **"Ping test"** button
  re-measures them on demand, and **Auto-connect** picks the fastest
  working server for you — if it fails mid-connect, the app clearly
  moves on to the next one. A "refresh servers" action shows its
  result.
- **Per-app proxy**, applied live; **SNI picker** with real ping values;
  **manual update check** (nothing downloads in the background); and a
  real **connection log** when something fails.
- **Ad blocking** with a switch in settings. Most site and app ads
  stop; YouTube and Instagram ads only get fewer, because they come
  from the same servers as the content.
- **DNS choice**: Google, Cloudflare, AdGuard, Quad9, or your own.
- **Simple and advanced routing**: Iranian sites and your local
  network go direct with one switch, and you can write your own
  domain and IP rules.
- **Proxy-only mode**, for when you do not want a system-wide VPN.
- **Total usage** on home and in settings, from the real tunnel
  counters.
- **Languages**: Persian, English, Chinese, Russian, Arabic.
- **Native design**: Material 3 with the Vazirmatn font, portrait
  only, day, night and automatic theme from the sun and moon button
  at the top of home. The globe turns green and the exit country
  blue only after a verified connection; speed, traffic and ping
  are real, with no fake numbers.

Speed and stability depend on your network, the exit country, and the
moment; Cypher does not promise a specific speed or country. If a
connection fails, try Auto, another exit country, another SNI, or enable
Psiphon/Tor — and check the connection log in Settings for the cause.

---

## سورس برنامه

سورس پوستهٔ سایفر در همین ریپو عمومی است: رابط کاربری، ظاهر برنامه و
منطق اتصال v2ray (نردبان اتصال، زنجیرهٔ Psiphon/Tor، کلید قطع اضطراری،
انتخاب SNI و کشور خروجی) را می‌توانید همین‌جا ببینید. بخش‌های حساس —
رمزنگاری کانفیگ‌ها، مدیریت سرورهای اختصاصی، ضد دست‌کاری و تحویل
به‌روزرسانی — خصوصی‌اند و در این ریپو نیستند؛ برای همین پوسته به‌تنهایی
بیلد نمی‌شود و نسخه‌های رسمی در صفحهٔ Releases منتشر می‌شوند.
مجوز: GPL-3.0 (فایل‌های LICENSE و NOTICE).

## Source

The Cypher shell source is public in this repository: the UI and the
v2ray connection logic (connect ladder, Psiphon/Tor chaining, kill
switch, SNI and exit-country selection). The sensitive parts — config
crypto, owner-server handling, anti-tamper and update delivery — are
private and not in this repo, so the shell alone does not build;
official builds are published in Releases. Licence: GPL-3.0 (see
LICENSE and NOTICE).

---

## تشکر و قدردانی

سایفر روی شانه‌های کار ارزشمند دیگران ایستاده است و از صمیم قلب از
سازندگانش سپاسگزاریم:

- **[CluvexStudio](https://github.com/CluvexStudio)**، سازندهٔ
  **[Aether](https://github.com/CluvexStudio/Aether)** — هستهٔ
  WARP/MASQUE سایفر که اتصال در شبکه‌های محدود را ممکن می‌کند.
- **[patterniha](https://github.com/patterniha)**، سازندهٔ
  **[PattNG](https://github.com/patterniha/PattNG)** — پایه‌ای که
  سایفر بر آن ساخته شده و از تجربه و زحمتش بسیار آموخته‌ایم.

از هر دو برای انتشار متن‌باز کارشان و خدمتی که به کاربران اینترنت آزاد
کرده‌اند ممنونیم. 🙏

## Acknowledgements

Cypher stands on the shoulders of others' valuable work, and we are
grateful to its creators:

- **[CluvexStudio](https://github.com/CluvexStudio)**, creator of
  **[Aether](https://github.com/CluvexStudio/Aether)** — Cypher's
  WARP/MASQUE core that makes connecting on restricted networks possible.
- **[patterniha](https://github.com/patterniha)**, creator of
  **[PattNG](https://github.com/patterniha/PattNG)** — the foundation
  Cypher is built on, and a project we have learned a great deal from.

Thank you both for releasing your work as open source and for what you
have done for users of a free internet. 🙏
