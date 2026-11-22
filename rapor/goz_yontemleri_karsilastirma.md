# Göz Durumu Yöntemlerinin Karşılaştırması (EAR / CNN / Hibrit)

## Veri
- **Kaynak:** Uygulamanın debug modda kaydettiği CSV — `rapor/veri/session_20261122_180449.csv`
- **Kayıt:** 175 sn, 4.306 kare (~24,6 FPS), tek katılımcı, iç mekân, gündüz ışığı
- **Etiket (ground truth):** Katılımcı gözlerini kapattığı sürece ekrandaki "Gözlerim kapalı" butonunu basılı tuttu
- **Seçili yöntem (kayıt sırasında):** Hibrit. Seçimden bağımsız olarak üç yöntemin kararı da her karede kaydedildi.

## Yöntem
- Kare bazında karşılaştırma: `ground_truth` ile `ear_closed`, `cnn_closed`, `hybrid_closed`
- Analize alınmayanlar:
  - Yüz tespit edilemeyen kareler
  - Etiket değişimlerinin **±300 ms** çevresi (butona basma/bırakmadaki el gecikmesi)
  - **88. saniyeden sonrası** (aşağıdaki "Veri kalitesi" bölümüne bakın)
- Hesaplama betiği: `tools/eye_method_eval.py`

```
python tools/eye_method_eval.py rapor/veri/session_20261122_180449.csv --end-sec 87
```

## Sonuçlar

### Baş önde (|yaw| ≤ 30°) — 1.728 kare (361 kapalı, 1.367 açık)

| Yöntem | Doğruluk | Kesinlik | Duyarlılık | F1 | Yanlış alarm (FP) | Kaçırma (FN) |
|---|---|---|---|---|---|---|
| EAR | %93,0 | %74,9 | %100 | 0,856 | 121 | 0 |
| CNN | %95,9 | %83,8 | %100 | 0,912 | 70 | 0 |
| **Hibrit** | **%97,0** | **%87,4** | **%100** | **0,933** | **52** | **0** |

### Baş yana dönük (|yaw| > 30°) — 207 kare (133 kapalı, 74 açık)

| Yöntem | Doğruluk | Kesinlik | Duyarlılık | F1 |
|---|---|---|---|---|
| EAR | %30,0 | %12,5 | %1,5 | 0,027 |
| CNN | %28,5 | %30,8 | %9,0 | 0,140 |
| Hibrit | %31,9 | %16,7 | %1,5 | 0,028 |

### Çalışma süresi
CNN (iki göz, GPU delegate): ortalama **10,9 ms**, medyan 10,3 ms, p95 15,8 ms. Toplam ortalama FPS 24,6.

## Bulgular
1. **Baş öndeyken üç yöntem de hiçbir kapalı kareyi kaçırmadı** (duyarlılık %100). Yöntemleri ayıran şey yanlış alarm sayısı.
2. **Hibrit yanlış alarmları en aza indirdi:** EAR'a göre %57 daha az yanlış alarm (121 → 52), kaçırma yok. "İki yöntem de kapalı derse kapalı" kuralı, tek yöntemin hatalarını süzüyor.
3. **EAR'ın yanlış alarmlarının bir kısmı gecikmeden kaynaklanıyor:** 121 yanlış alarmın 50'si etiket değişiminden sonraki 2 sn içinde, çoğu da gözün açılmasından hemen sonra. EAR'a uygulanan 5 karelik hareketli ortalama göz açılışını geç fark ediyor. CNN'in yanlış alarmları ise bu dönemde yoğunlaşmıyor (70'in 6'sı).
4. **Baş yana çok dönükken (yaw ≈ 45–54°) üç yöntem de başarısız:** Gözler kapalıyken bile "açık" kararı verildi. Bu açıda yüz landmark'ları güvenilmez ve göz kırpması kayıyor. Bu durum zaten "dikkat dağınıklığı" uyarısını tetikler (|yaw| > 30°), ama gözün kapalı olduğu bu açıda tespit edilemez.

## Veri kalitesi ve sınırlılıklar
- **88. saniyeden sonraki etiketler güvenilir değil.** Bu bölümde, toplam ~30 sn süren 10 aralıkta (0,7–6,3 sn) buton basılı değilken EAR ve CNN birlikte "kapalı" dedi. İncelenen en uzun 7 aralıkta EAR ≈ 0,03–0,10 ve CNN olasılığı 0,80–1,00; değerler etiketli kapanmalarla aynı. Hafif aşağı bakış EAR'ı bu kadar düşürmez; ayrıca bu aralıklardan en az ikisinde baş açısı tamamen normal. En açık örnek: buton 103,1. sn'de bırakılmış, gözler 107,5. sn'ye kadar kapalı kalmış. Bu nedenle bu aralıkların etiketlenmemiş gerçek kapanmalar olduğu ve analize alınmaması gerektiği sonucuna varıldı.
- **Örneklem küçük:** Tek kişi, tek oturum. Baş öndeyken yalnızca 2 kapanma (toplam ~16 sn) var; baş dönükken 1 kapanma.
- **Koşul çeşitliliği yok:** Gözlük, düşük ışık ve araç içi titreşim test edilmedi.
- **Kare bazlı metrik:** Ardışık kareler bağımsız değil. Olay bazlı (her kapanma bir olay) değerlendirme daha az iyimser sonuç verebilir.

## Önerilen veri toplama protokolü (daha sağlam sonuç için)
- 3–5 katılımcı. Her biri için ayrı oturum ve oturum başında kalibrasyon.
- Her koşulda 10'ar kapanma (1–3 sn) + arada en az 5 sn açık göz: baş önde, hafif aşağı bakış, baş yana dönük, gözlüklü, loş ışık.
- Buton sadece gözler kapalıyken basılı tutulmalı. Butona basmadan göz kapatılmamalı (aksi hâlde yanlış alarm sayılır).
