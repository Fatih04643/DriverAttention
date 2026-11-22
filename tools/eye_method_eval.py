"""
Göz durumu yöntemlerinin (EAR / CNN / Hibrit) etiketli veriyle karşılaştırılması.

Uygulamanın debug modda kaydettiği CSV'yi okur. "Gözlerim kapalı" butonuyla toplanan
ground_truth sütununu her yöntemin kararıyla (ear_closed, cnn_closed, hybrid_closed)
kare kare karşılaştırır ve doğruluk / kesinlik / duyarlılık / F1 hesaplar.

Sadece Python standart kütüphanesi kullanır.

Kullanım:
    python tools/eye_method_eval.py session_XXXX.csv [--end-sec 87] [--guard-ms 300] [--max-yaw 30]

  --end-sec   Sadece ilk N saniyeyi kullan (etiketlerin güvenilir olduğu bölüm)
  --guard-ms  Etiket değişiminin ± bu kadar çevresindeki kareleri atla
              (butona basma/bırakma el gecikmesi haksız hata saydırmasın)
  --max-yaw   |yaw| bu değerden büyük kareleri ayrıca raporla (baş yana dönük)
"""
import argparse
import csv
import sys

# Windows konsolu (cp1254) bazı karakterleri yazamaz; çıktıyı UTF-8 yap
if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")


def load(path):
    with open(path, encoding="utf-8") as f:
        return list(csv.DictReader(f))


def metrics(rows, idx, col):
    tp = fp = tn = fn = 0
    for i in idx:
        truth = rows[i]["ground_truth"] == "1"
        pred = rows[i][col] == "1"
        if truth and pred:
            tp += 1
        elif pred:
            fp += 1
        elif truth:
            fn += 1
        else:
            tn += 1
    n = tp + fp + tn + fn
    prec = tp / (tp + fp) if tp + fp else float("nan")
    rec = tp / (tp + fn) if tp + fn else float("nan")
    f1 = 2 * prec * rec / (prec + rec) if (prec + rec) else float("nan")
    return {"n": n, "tp": tp, "fp": fp, "fn": fn, "tn": tn,
            "acc": (tp + tn) / n if n else float("nan"), "prec": prec, "rec": rec, "f1": f1}


def report(title, rows, idx):
    closed = sum(rows[i]["ground_truth"] == "1" for i in idx)
    print(f"\n{title}: {len(idx)} kare (kapalı etiketli {closed}, açık {len(idx) - closed})")
    print(f"  {'Yöntem':7} {'Doğruluk':>9} {'Kesinlik':>9} {'Duyarlılık':>10} {'F1':>6}    TP    FP    FN     TN")
    for col, name in [("ear_closed", "EAR"), ("cnn_closed", "CNN"), ("hybrid_closed", "Hibrit")]:
        m = metrics(rows, idx, col)
        print(f"  {name:7} {m['acc'] * 100:8.1f}% {m['prec'] * 100:8.1f}% {m['rec'] * 100:9.1f}% "
              f"{m['f1']:6.3f} {m['tp']:5d} {m['fp']:5d} {m['fn']:5d} {m['tn']:6d}")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("csv")
    ap.add_argument("--end-sec", type=float, default=None)
    ap.add_argument("--guard-ms", type=int, default=300)
    ap.add_argument("--max-yaw", type=float, default=30.0)
    a = ap.parse_args()

    rows = load(a.csv)
    t = [int(r["t_ms"]) for r in rows]
    transitions = [t[i] for i in range(1, len(rows)) if rows[i]["ground_truth"] != rows[i - 1]["ground_truth"]]
    end_ms = a.end_sec * 1000 if a.end_sec is not None else float("inf")

    def usable(i):
        r = rows[i]
        return (t[i] <= end_ms and r["face"] == "1" and r["cnn_prob"] != ""
                and not any(abs(t[i] - x) <= a.guard_ms for x in transitions))

    base = [i for i in range(len(rows)) if usable(i)]
    frontal = [i for i in base if abs(float(rows[i]["yaw"])) <= a.max_yaw]
    turned = [i for i in base if abs(float(rows[i]["yaw"])) > a.max_yaw]

    print(f"Dosya: {a.csv}  |  etiket değişimi: {len(transitions)}  |  koruma: ±{a.guard_ms} ms")
    report(f"Baş önde (|yaw| <= {a.max_yaw:.0f}°)", rows, frontal)
    report("Tüm kareler", rows, base)
    if turned:
        report(f"Sadece baş yana dönük (|yaw| > {a.max_yaw:.0f}°)", rows, turned)

    ms = sorted(float(r["cnn_ms"]) for r in rows if r["cnn_ms"])
    if ms:
        print(f"\nCNN süresi (iki göz): ortalama {sum(ms) / len(ms):.1f} ms, medyan {ms[len(ms) // 2]:.1f} ms, "
              f"p95 {ms[int(len(ms) * 0.95)]:.1f} ms")


if __name__ == "__main__":
    main()
