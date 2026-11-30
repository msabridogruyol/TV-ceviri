#!/usr/bin/env python3
"""
Tatoeba (tatoeba.org, CC BY 2.0 FR) İngilizce-Türkçe cümle çiftlerinden uygulamanın hazır paketini üretir.
Çıktı: sıralı "anahtar<TAB>türkçe" satırları (anahtar = İngilizcenin yalnızca harf/rakamları, küçük harf).
Yalnızca oyunlarda işe yarayacak kısa ve günlük cümleler alınır.
"""
import json, re, sys, unicodedata

kaynak, hedef = sys.argv[1], sys.argv[2]

def anahtar(s):
    return "".join(ch for ch in s.lower() if ch.isalnum())

def alanlar(kayit):
    """Veri kümesindeki alan adlarına bakmadan İngilizce ve Türkçe metni bul."""
    if "translation" in kayit and isinstance(kayit["translation"], dict):
        kayit = kayit["translation"]
    en = tr = None
    for k, v in kayit.items():
        if not isinstance(v, str):
            continue
        kl = k.lower()
        if kl in ("en", "eng", "english", "source", "src") or kl.startswith("en"):
            en = v
        elif kl in ("tr", "tur", "turkish", "target", "tgt") or kl.startswith("tr") or kl.startswith("tur"):
            tr = v
    return en, tr

ciftler = {}
okunan = 0
with open(kaynak, encoding="utf-8") as f:
    for satir in f:
        satir = satir.strip()
        if not satir:
            continue
        try:
            kayit = json.loads(satir)
        except Exception:
            continue
        en, tr = alanlar(kayit)
        if not en or not tr:
            continue
        okunan += 1
        en = en.strip(); tr = tr.strip().replace("\t", " ").replace("\n", " ")
        kelime = len(en.split())
        if kelime == 0 or kelime > 10 or len(en) > 80 or len(tr) > 120:
            continue
        k = anahtar(en)
        if len(k) < 4:
            continue
        # Aynı İngilizce için birden çok Türkçe varsa en kısa olanı tut (altyazıda daha okunur)
        if k not in ciftler or len(tr) < len(ciftler[k]):
            ciftler[k] = tr

with open(hedef, "w", encoding="utf-8") as f:
    for k in sorted(ciftler):
        f.write(k + "\t" + ciftler[k] + "\n")

print(f"okunan cift: {okunan}, pakete giren: {len(ciftler)}")
if len(ciftler) < 1000:
    sys.exit("Paket beklenenden kucuk: veri bicimi degismis olabilir")
