# Akıllı Sürücü Dikkat Sistemi (Driver Attention Monitoring) — Android

Bu bir bilgisayar mühendisliği bitirme projesidir. Geliştirici Kotlin/Android'e hâkim değil; kodu sen (Claude Code) yazıyorsun. Bu yüzden:

- Her adımı küçük tut, her adımdan sonra projenin **derlendiğinden emin ol** (`./gradlew assembleDebug`).
- Kodda **Türkçe yorum satırları** kullan; özellikle algoritma kısımlarında (EAR, MAR, PERCLOS, baş pozu) "ne yapıyor ve neden" açıkla. Geliştirici bu kodu jüriye anlatacak.
- Değişken/fonksiyon/sınıf isimleri İngilizce olsun.
- Her adımın sonunda neyi değiştirdiğini ve telefonda nasıl test edileceğini Türkçe, kısa özetle.
- Kullanıcıya sormadan büyük mimari değişiklik yapma.

## Amaç

Telefonun ön kamerasıyla sürücünün yüzünü gerçek zamanlı izleyip şunları algılamak ve uyarmak:

1. **Uyuşukluk / mikro uyku** — gözlerin uzun süre kapalı kalması
2. **Esneme** — yorgunluk belirtisi
3. **Dikkat dağınıklığı** — başın uzun süre yoldan başka yöne dönük olması (yana/aşağı)
4. **Yüz tespit edilemiyor** — sürücü kameranın görüş alanında değil

Tüm işlem **cihaz üzerinde (on-device)** yapılır; internet gerekmez, görüntü hiçbir yere gönderilmez.

## Teknoloji

- Dil: **Kotlin**
- UI: **Jetpack Compose** (Material 3)
- Kamera: **CameraX** (Preview + ImageAnalysis, `STRATEGY_KEEP_ONLY_LATEST`)
- Yüz landmark: **MediaPipe Tasks Vision – Face Landmarker** (`face_landmarker.task` modeli `assets/` içinde), `RunningMode.LIVE_STREAM`, mümkünse **GPU delegate** (desteklenmezse CPU'ya düş)
- Opsiyonel (Faz 6): **TensorFlow Lite** ile göz açık/kapalı sınıflandırıcı
- Mimari: **MVVM** (ViewModel + StateFlow), tek Activity
- Kalıcı veri: **Room** (sürüş oturumları ve uyarı kayıtları)
- minSdk 24, kütüphanelerin güncel kararlı sürümleri

## Paket yapısı (önerilen)

```
com.example.driverattention
├── camera/        # CameraX kurulumu, frame analyzer
├── detection/     # FaceLandmarkerHelper (MediaPipe sarmalayıcı)
├── analysis/      # EarCalculator, MarCalculator, HeadPoseEstimator, PerclosTracker, DriverStateEngine
├── alert/         # AlertManager (ses, titreşim, görsel)
├── data/          # Room entity/dao/repository
├── ui/            # Compose ekranları: Monitor, Calibration, History, Settings
└── MainActivity.kt
```

## Algoritmalar

### EAR (Eye Aspect Ratio)
`EAR = (|p2-p6| + |p3-p5|) / (2 * |p1-p4|)`

MediaPipe Face Mesh indeksleri:
- Sol göz: p1=33, p2=160, p3=158, p4=133, p5=153, p6=144
- Sağ göz: p1=362, p2=385, p3=387, p4=263, p5=373, p6=380

İki gözün ortalaması kullanılır. Normalize koordinatları piksele çevirmeden önce görüntü en-boy oranını hesaba kat.

### MAR (Mouth Aspect Ratio)
Dikey: 13 (üst dudak iç) – 14 (alt dudak iç); yatay: 78 – 308.
`MAR = |13-14| / |78-308|`

### Baş pozu
Face Landmarker'ın `facialTransformationMatrixes` çıktısından (veya burun ucu 1, çene 152, göz köşeleri 33/263, ağız köşeleri 61/291 ile solvePnP benzeri hesapla) **yaw / pitch / roll** açıları.

### PERCLOS
Son 60 saniyede gözlerin kapalı (EAR < eşik) olduğu karelerin yüzdesi. Kayan pencere (ring buffer, zaman damgalı).

### Kalibrasyon
Uygulama açılışında ~5–10 sn kullanıcıdan düz bakması istenir; ortalama açık-göz EAR'ı ölçülür.
`EAR_eşik = kalibre_EAR * 0.75` (ayarlardan değiştirilebilir). Kalibrasyon yoksa varsayılan 0.21.

### Karar mantığı (DriverStateEngine)
Gürültüyü azaltmak için değerlere hareketli ortalama (son ~5 kare) uygula.

| Durum | Koşul (varsayılan, ayarlanabilir) | Seviye |
|---|---|---|
| Mikro uyku | EAR < eşik, **≥ 1.5 sn** kesintisiz | KRİTİK |
| Yorgunluk | PERCLOS ≥ %15 (60 sn pencere) | UYARI |
| Esneme | MAR > 0.6, ≥ 1 sn; 5 dk içinde ≥ 3 esneme → yorgunluk | UYARI |
| Dikkat dağınıklığı | \|yaw\| > 30° veya pitch < -20° (aşağı), **≥ 2 sn** | UYARI |
| Yüz yok | ≥ 3 sn yüz tespit edilemedi | BİLGİ |

Aynı uyarı art arda tetiklenmesin (cooldown, ~5 sn).

## Uyarılar (AlertManager)
- KRİTİK: yüksek sesli alarm (ToneGenerator veya `res/raw` ses), güçlü titreşim, tam ekran kırmızı yanıp sönme
- UYARI: kısa bip + titreşim + turuncu banner
- Sesli uyarı için TextToSpeech (Türkçe): "Dikkat! Lütfen yola odaklanın." / "Yorgun görünüyorsunuz, mola verin."

## Ekranlar
1. **Monitor** — kamera önizlemesi (isteğe bağlı landmark overlay), canlı EAR/MAR/yaw/pitch/PERCLOS değerleri, FPS, durum göstergesi (yeşil/turuncu/kırmızı), Başlat/Durdur
2. **Calibration** — geri sayım + yönlendirme
3. **History** — geçmiş sürüş oturumları: süre, uyarı sayıları, uyarı zaman çizelgesi
4. **Settings** — eşikler, ses/titreşim aç-kapa, overlay göster/gizle, debug modu

## Performans hedefleri
- Orta seviye telefonda ≥ 15 FPS (hedef 25–30)
- Analiz çözünürlüğü 640x480 civarı
- Ana thread'i bloklama; analiz arka plan executor'ında
- Ekran açık kalsın (`FLAG_KEEP_SCREEN_ON`) sürüş sırasında
- FPS ve kare başına işlem süresini ölç, debug modda göster (rapor için gerekli)

## Test / değerlendirme (rapor için)
- `analysis/` paketindeki saf Kotlin sınıfları için **birim testleri** (EAR/MAR hesaplama, PERCLOS penceresi, karar motoru zamanlamaları)
- Debug modda ölçümleri CSV olarak dışa aktarma (zaman, EAR, MAR, yaw, pitch, durum) → raporda grafik çizmek için

## Geliştirme fazları
1. Proje iskeleti + izinler + CameraX önizleme (ön kamera)
2. MediaPipe Face Landmarker entegrasyonu + landmark overlay + FPS
3. EAR, MAR, baş pozu hesapları + ekranda canlı değerler
4. Kalibrasyon + DriverStateEngine + AlertManager
5. Room ile geçmiş + History ve Settings ekranları + CSV dışa aktarma
6. (Opsiyonel) TFLite göz sınıflandırıcı, düşük ışık iyileştirmesi (histogram eşitleme), birim testlerinin tamamlanması

Bir faz bitmeden sonrakine geçme.

**Faz 1–6 tamamlandı.** Aşağıdaki fazlar geliştirme aşamasıdır.

---

## Faz 7 — Yorgunluk Skoru (0–100)

Tek tek uyarıların ötesinde, sürücünün genel yorgunluğunu sürekli izleyen bir skor.

`analysis/FatigueScoreCalculator.kt` (saf Kotlin, birim testli). Her bileşen 0–1 arasına normalize edilir:

| Bileşen | Normalizasyon | Ağırlık |
|---|---|---|
| PERCLOS (60 sn) | `min(PERCLOS / 0.30, 1)` | 0.35 |
| Uzun göz kapanmaları (> 0.5 sn), son 5 dk | `min(sayı / 5, 1)` | 0.20 |
| Esneme sayısı, son 10 dk | `min(sayı / 4, 1)` | 0.15 |
| Dikkat dağınıklığı olayları, son 5 dk | `min(sayı / 5, 1)` | 0.10 |
| Kesintisiz sürüş süresi | `min(dakika / 120, 1)` | 0.10 |
| Göz kırpma süresi ortalaması (son 2 dk) | `clamp((ort_ms - 150) / 250, 0, 1)` | 0.10 |

`skor = 100 * Σ(ağırlık * bileşen)`, ardından üstel hareketli ortalama (α = 0.05, saniyede bir güncelleme) ile yumuşatılır. Ağırlıklar ve sınırlar `Settings`'ten değil, sabitler dosyasından gelsin (raporda tablo olarak verilecek).

Seviyeler:
| Skor | Seviye | Davranış |
|---|---|---|
| 0–29 | Normal (yeşil) | — |
| 30–59 | Hafif yorgun (sarı) | Ekranda bilgi |
| 60–79 | Yorgun (turuncu) | TTS: "Yorgunluk belirtileri artıyor, mola vermeyi düşünün." (10 dk'da en fazla 1 kez) |
| 80–100 | Çok yorgun (kırmızı) | TTS + titreşim: "Lütfen en kısa sürede mola verin." + "Mola yeri bul" butonu |

- "Mola yeri bul" butonu: `geo:0,0?q=dinlenme tesisi` / `benzin istasyonu` intent'iyle harita uygulamasını açar.
- Monitor ekranında yarım daire gösterge (gauge) + bileşen dökümü (debug modda).
- Skor zaman serisi Room'a kaydedilsin (her 10 sn); History'deki oturum detayında **skor–zaman grafiği** (Compose Canvas ile çiz, ek kütüphane gerekirse Vico kullan) ve uyarıların grafikteki işaretleri.
- CSV'ye `fatigue_score` sütunu ekle.

## Faz 8 — Hıza Duyarlı Uyarılar (GPS)

Araç dururken (kırmızı ışık, park) gereksiz alarm çalmasın; hız arttıkça dikkat dağınıklığı toleransı azalsın.

- `ACCESS_FINE_LOCATION` izni; `FusedLocationProviderClient`, 1 sn aralık. Hız `Location.speed` (m/s → km/sa), son 3 ölçümün medyanı. GPS yok/izin yoksa: hız bilinmiyor → mevcut (Faz 4) davranış.
- `analysis/SpeedPolicy.kt` (saf Kotlin, birim testli):

| Hız | Dikkat dağınıklığı süresi | Mikro uyku | Diğer |
|---|---|---|---|
| < 5 km/sa (duruyor) | uyarı yok | sadece görsel uyarı | esneme/PERCLOS kaydedilir, uyarı yok |
| 5–30 km/sa | 3.0 sn | normal | normal |
| 30–70 km/sa | 2.0 sn | normal | normal |
| 70–100 km/sa | 1.5 sn | normal | normal |
| > 100 km/sa | 1.0 sn | normal + daha yüksek ses | normal |

- Monitor ekranında anlık hız ve "Duruyor / Sürüşte" rozeti.
- **Simülasyon modu (zorunlu):** Settings → Debug'da "Hızı simüle et" anahtarı + 0–150 km/sa kaydırıcı. Geliştirici araç kullanırken test yapmamalı; tüm testler simüle hızla masa başında yapılabilmeli. Simülasyon açıkken ekranda belirgin "SİMÜLASYON" etiketi.
- CSV'ye `speed_kmh` ve `speed_source` (gps/sim/none) sütunları ekle.

## Faz 9 — CNN Göz Durumu Modeli (TFLite)

Model Colab'da eğitildi (`goz_modeli_egitimi.ipynb`). `app/src/main/assets/` içinde `eye_state.tflite` ve `model_info.json` var. **Ön işlemeyi `model_info.json`'daki adımlara birebir uy** — eğitimle aynı olmazsa model yanlış çalışır.

- Bağımlılık: TensorFlow Lite / LiteRT Android runtime (güncel kararlı). Mümkünse GPU delegate, olmazsa XNNPACK CPU.
- `detection/EyeStateClassifier.kt`:
  - Giriş `[1,64,64,1] float32`, gri tonlama `0.299R+0.587G+0.114B`, `/255`.
  - Göz kutusu: sol göz landmark 33,133,159,145 / sağ göz 362,263,386,374 → kare kutu + her yöne göz genişliğinin %30'u pay. Görüntü sınırlarına clamp.
  - Kırpmayı **aynalanmamış** analiz karesinden yap (önizleme aynalı olabilir, analiz karesi değil).
  - İki göz ayrı çalıştırılır, çıktıların ortalaması = `closedProb`. Eşik `model_info.json`'daki `threshold`.
  - Debug modda kırpılmış 64x64 göz görüntülerini ekranın köşesinde küçük göster (doğru kırpıldığını görmek için).
- Settings'e **Göz durumu yöntemi** seçeneği: `EAR` / `CNN` / `Hibrit` (varsayılan Hibrit).
  - Hibrit: göz kapalı ⇔ `EAR < eşik` VE `closedProb > threshold`; veya ikisinden biri çok güçlüyse (`EAR < 0.8*eşik` veya `closedProb > 0.9`).
- Seçili yöntemden bağımsız olarak **her karede üç yöntemin de kararını hesapla ve CSV'ye yaz**: `ear_closed`, `cnn_prob`, `cnn_closed`, `hybrid_closed`, ayrıca `cnn_ms` (çıkarım süresi). Bu, raporda yöntem karşılaştırması için.
- **Etiketleme modu (Debug):** Ekranda basılı tutulan bir "Gözlerim kapalı" butonu; basılıyken CSV'de `ground_truth=1`, değilken `0`. Böylece geliştirici kendi yüzüyle etiketli test verisi toplayıp üç yöntemin doğruluğunu karşılaştırabilir.
- Debug ekranında: CNN çıkarım süresi (ms), toplam FPS (CNN eklenince FPS düşüşünü raporda göstermek için).

---

## Faz 10 — Arayüz Yenileme ("Gece gösterge paneli")

Faz 1–9'daki **işlevsellik değişmeyecek**; sadece görünüm ve ekran düzeni yenilenecek. Algoritmalara, eşiklere, Room şemasına ve CSV formatına dokunma.

### Genel kurallar
- Uygulama her zaman **koyu tema** (sistem temasından bağımsız). Material 3'ün varsayılan mor `dynamicColor`'ını kapat; aşağıdaki renkleri `ui/theme/` içinde tek bir yerde tanımla.
- Yeşil / sarı / turuncu / kırmızı **sadece sürücü durumu ve yorgunluk seviyesi** için kullanılır. Etkileşimli öğeler (seçili sekme, link, vurgu) tek bir camgöbeği vurgu rengiyle.
- Hız birimi her yerde **"km/sa"** (km/s yanlış; km/s = kilometre/saniye).
- Ekranda İngilizce veya kısaltılmış metin kalmasın ("UNKNOWN" → "Bilinmiyor", "Dikkat dğ" → "Dikkat dağınıklığı" vb.). Tüm metinler `strings.xml`'de.
- Dokunma hedefleri en az 48 dp. Hiçbir öğe başka bir öğenin üstüne binmesin.

### Renkler
| Ad | Hex | Kullanım |
|---|---|---|
| bg | `#0B0F14` | Ekran zemini |
| surface | `#131A23` | Kartlar |
| surface2 | `#1B2430` | Kart içi kutucuklar, ikincil buton, kamera arka planı |
| border | `#263142` | Kart kenarlığı (1 dp) |
| navBar | `#0F141B` | Alt menü zemini |
| text | `#E8EDF3` | Ana metin |
| textMuted | `#93A1B2` | Etiketler, ikincil metin |
| accent | `#38BDF8` | Seçili sekme, linkler, geliştirici paneli vurguları |
| ok | `#34D399` (metin `#6EE7B7`, zemin `#10251D`) | Dikkatli / Dinç |
| mild | `#FACC15` (metin `#FDE68A`, zemin `#2A2410`) | Hafif yorgun (30–59) |
| warn | `#FB923C` (metin `#FDBA74`, zemin `#2B1A0E`) | Yorgun (60–79), UYARI seviyesi |
| critical | `#DC2626` (açık `#EF4444`, metin `#FCA5A5`, zemin `#1A0709`) | Çok yorgun (80+), KRİTİK |

### Yazı tipleri
- **Inter** (metinler) ve **Space Grotesk** (büyük sayılar: süre, hız, yorgunluk skoru). Geliştirici panelindeki sayılar için **JetBrains Mono**.
- Fontları `res/font/` içine TTF olarak göm (internetsiz çalışmalı). Hepsi Google Fonts'tan ücretsiz (OFL lisans).
- Sayılarda `fontFeatureSettings = "tnum"` (rakamlar zıplamasın).
- Boyutlar: ekran başlığı 28 sp bold; durum başlığı 22 sp bold; büyük sayılar 30–44 sp; gövde 14–16 sp; etiket 12–13 sp.

### Şekiller
Kart köşe yarıçapı 20 dp, kutucuk 12 dp, buton 16 dp, rozet/hap (pill) tam yuvarlak. Kart iç boşluğu 14–18 dp, ekran kenar boşluğu 18 dp, öğeler arası 10–14 dp.

### Alt menü
3 sekme: **İzleme** (göz ikonu), **Geçmiş** (saat/geri ikonu), **Ayarlar** (kaydırıcı ikonu). Seçili sekme `accent` renkli ikon + yazı; arka plan hapı yok. Zemin `navBar`, üstte 1 dp `surface2` çizgi. Kritik uyarı ekranında alt menü gizlenir.

### Ekran 1 — İzleme / Sürüş modu (debug kapalı, varsayılan)
Yukarıdan aşağı:
1. **Üst satır:** solda "Sürüş süresi" etiketi + altında `00:12:48` (Space Grotesk 22 sp). Sağda durum hapı: nokta + "İzleniyor" (ok renkleri) / "Durduruldu" (gri) / "Kalibre ediliyor" (accent).
2. **Kamera önizlemesi:** ~300 dp yükseklik, 24 dp köşe, kırpılmış (tam ekran değil). Yüz algılanınca yüzün etrafında 4 köşe çerçevesi (ok renginde; uyarıda warn/critical). Sol altta yarı saydam haplar: "Yüz algılandı" / "Yüz bulunamadı", "Gözler açık" / "Gözler kapalı". Landmark noktaları bu modda gösterilmez.
3. **Durum kartı:** solda 48 dp daire içinde ikon (✓ / ! / göz), sağda büyük başlık + açıklama:
   - Normal: "Dikkatli" — "Yola odaklısınız. İyi yolculuklar."
   - Dikkat dağınıklığı: "Yola bakın" — "Başınız 2 saniyedir yola dönük değil." (warn renkleri)
   - Esneme/PERCLOS: "Yorgunluk belirtisi" — "Mola vermeyi düşünün." (warn)
   - Yüz yok: "Yüz bulunamadı" — "Telefonu yüzünüzü görecek şekilde yerleştirin." (gri)
4. **İki kutucuk yan yana (grid 2 sütun):**
   - **Yorgunluk:** yarım daire yay (ibre YOK). Yay kalınlığı 14 dp, arka plan `border`, dolu kısım seviye renginde. Sayı yayın **altında ortada** (Space Grotesk 30 sp), altında seviye adı (Dinç / Hafif yorgun / Yorgun / Çok yorgun) seviye renginde. Sayı yayın çizgisiyle asla kesişmesin.
   - **Hız:** "Hız" etiketi, büyük sayı (44 sp) + "km/sa", altta konum ikonu + "GPS · Sürüşte" / "GPS · Duruyor" / "GPS bekleniyor" / "Simülasyon" (simülasyonda accent değil warn renkli "SİMÜLASYON" hapı).
5. **Butonlar:** "Başlat" (accent zemin, koyu metin) / çalışırken "Sürüşü bitir" (zemin `#2A1215`, kenarlık `#5B2328`, metin `#FCA5A5`) — tam genişlik; yanında 132 dp "Kalibre et" (surface2). **"Noktalar" butonu ana ekrandan kaldırılır** (Ayarlar'da zaten var).

### Ekran 2 — Kritik uyarı (mikro uyku vb. KRİTİK seviyede)
Normal ekranın üstüne tam ekran açılan katman; alt menü gizli.
- Zemin `#1A0709`, ekran kenarında 6 dp `#DC2626` çerçeve (yanıp sönebilir, 1 Hz).
- Üst satır: solda kırmızı hap "● KRİTİK" (beyaz metin), sağda hız (km/sa).
- Küçük kamera önizlemesi (120×150 dp, kırmızı kenarlık) + yanında kart: "Gözler kapalı", büyük süre `2,9 sn` (canlı artar), dolan ilerleme çubuğu, altında "Sınır: 1,5 sn".
- Ortada 112 dp kırmızı daire içinde kapalı göz ikonu (etrafında 2 halka, nabız animasyonu), altında **"UYANIN!"** (46 sp, extra bold, beyaz) ve "Gözleriniz kapalı. Hemen yola odaklanın."
- Büyük beyaz buton **"Uyanığım"** (64 dp yükseklik, metin `#7F1D1D`) → alarmı susturur, katmanı kapatır (cooldown kuralları aynen geçerli).
- En altta kart: "Bu sürüşte N. uyarı. Mola vermeniz önerilir." + "Mola yeri" linki (Faz 7'deki harita intent'i).
- **Yorgunluk göstergesi bu katmanda gösterilmez** (KRİTİK ile "Dinç" çelişkisi olmasın).
- Gözler açılınca katman 1 sn sonra kendiliğinden kapanır.

### Ekran 3 — İzleme / Geliştirici modu (Ayarlar → Debug modu açık)
- Kamera üstte ~262 dp, **tam genişlik**; landmark noktaları (ayar açıksa) accent renkte küçük noktalar.
- Kameranın üstünde yarı saydam haplar: sol üst durum ("● Dikkatli") + "Yorgunluk 24"; sağ üst `24,6 FPS · GPU` (mono); sol alt "478 nokta · ışık 209".
- Altında **aşağıdan açılan panel (bottom sheet)**, üst köşeleri 24 dp, `surface` zemin, tutma çubuğu. Panel küçültülebilir (sağ üstte ⌄ butonu); küçükken sadece başlık satırı görünür ve kamera büyür. Panel içeriği kaydırılabilir.
  1. Başlık: "Geliştirici paneli" + kırmızı hap "● CSV kaydı" (kayıt açıkken).
  2. İki kırpılmış göz görüntüsü (58 dp) + altlarında CNN olasılığı (Sol/Sağ); yanında "Göz kararı · CNN 4,8 ms" ve etiketler: "EAR açık/kapalı", "CNN açık/kapalı", "Hibrit: AÇIK/KAPALI" (aktif yöntem kenarlıklı; açık = ok renkleri, kapalı = critical renkleri).
  3. 3 sütunlu kutucuklar: EAR (altında eşik), MAR (eşik), PERCLOS (eşik), Yaw (fark), Pitch (fark), Hız bandı (Türkçe: Bilinmiyor / Duruyor / 5–30 / 30–70 / 70–100 / 100+). Değerler JetBrains Mono 17 sp.
  4. "Yorgunluk bileşenleri" + sağda "ham 24,0": her bileşen için satır (ad | ilerleme çubuğu accent | katkı "+8,8").
  5. En altta tam genişlik **"Gözlerim kapalı — basılı tut (etiket)"** butonu (kesik çizgili accent kenarlık, zemin `#0E2230`). Basılıyken dolu accent zemin + "Etiketleniyor…".
- Uyarılar geliştirici modunda da Ekran 2'deki tam ekran katmanla gösterilir; panelin üstüne binen banner kullanılmaz.

### Ekran 4 — Geçmiş
- Başlık "Sürüş Geçmişi" (28 sp bold).
- **Özet kartı "Son 7 gün":** 3 sütun — sürüş sayısı, toplam süre ("4 dk 43 sn"), toplam uyarı. 10 sn altı oturumlar özete dahil edilmez.
- **Oturum kartları** (en yeni üstte), tıklanınca oturum detayına gider:
  - Solda 54 dp daire rozet: o oturumun **en yüksek yorgunluk skoru**, seviye renginde 3 dp halka + seviye zemini.
  - Sağda: "Bugün, 18:34" / "Dün, 09:12" / "19 Kas, 17:28" (16 sp semibold) ve sağda süre (muted).
  - Altında seviye renginde tek satır: "Hafif yorgun · 3 uyarı".
  - Altında küçük gri etiketler (surface2 zemin): "Mikro uyku 3", "PERCLOS 2", "Dikkat 2", "Esneme 1", "Sık esneme 1" — sadece sıfır olmayanlar.
  - Sağda › ok ikonu. Kart içinde başka renk kullanılmaz.
- **10 sn'den kısa oturumlar varsayılan olarak gizli**; listenin altında "2 kısa test sürüşü gizlendi (10 sn altı)" + "Göster" linki (accent).
- Oturum detayı ekranı (Faz 7'deki grafik) aynı renk sistemine uyarlanır.

### Ekran 5 — Ayarlar
Mevcut düzen korunur, sadece:
- Renkler yeni temaya uyarlanır (mor yerine accent; anahtarlar ve kaydırıcılar accent).
- Bölümler: **Uyarılar** (alarm, titreşim, sesli uyarı) → **Göz durumu yöntemi** (EAR/CNN/Hibrit seçici) → **Gelişmiş ayarlar** (varsayılan **kapalı**, açılır-kapanır başlık): kalibrasyon katsayısı, EAR eşiği, mikro uyku süresi, PERCLOS, MAR, dikkat dağınıklığı süresi → **Geliştirici** (düşük ışık, yüz noktaları, debug modu, yorgunluk simülasyonu, hız simülasyonu) → "Varsayılanlara dön".
- Kaydırıcılardaki çok sayıda nokta (tick) kaldırılır.

### Kabul kriterleri
- [ ] Debug kapalıyken İzleme ekranında hiçbir teknik sayı (EAR, FPS…) görünmüyor.
- [ ] Hiçbir ekranda öğeler üst üste binmiyor (küçük ekranlı telefonda da kontrol et, ör. 360 dp genişlik).
- [ ] Kritik uyarıda yorgunluk göstergesi görünmüyor; "Uyanığım" alarmı susturuyor.
- [ ] Yorgunluk sayısı yayın çizgisiyle kesişmiyor.
- [ ] Uygulamada "km/s", "UNKNOWN" veya kısaltılmış Türkçe metin yok.
- [ ] Mor renk hiçbir yerde kalmadı.
