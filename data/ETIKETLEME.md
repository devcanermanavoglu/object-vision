# Etiketleme Yönergesi — v0.1

Test kümesi: `data/testset/` (Houzz örneği, CC BY-NC 4.0: yalnızca dahili test; ticari model eğitiminde kullanılmaz).
Araç: `cd services/ai && uv run uvicorn label_app:app --port 8001` → http://localhost:8001

## Sınıflar

| Sınıf | Kapsam | Kapsam dışı |
|---|---|---|
| wardrobe | Boy dolabı, gardırop | Gömme dolap (duvar içinde) |
| cabinet | Komodin, şifonyer, alçak dolap, TV ünitesi, mutfak üst dolabı | Tezgah altı gömme dolap |
| bookshelf | Ayaklı kitaplık, raf ünitesi | Duvar rafı (→ shelf) |
| shelf | Duvara asılı raf, raf ünitesindeki tek raf kullanılmaz | — |
| television | TV, büyük monitör | Dizüstü bilgisayar |
| mirror | Duvar/boy aynası, dolap kapağı aynası | Pencere yansıması |
| picture frame | Çerçeveli tablo, kanvas, poster | Duvara boyanmış desen |
| vase | Vazo, dekoratif kavanoz | Bardak, kupa |
| potted plant | Saksılı bitki, boş büyük saksı | Kesme çiçek (→ vase) |
| chandelier | Avize, sarkıt lamba | Gömme spot, masa lambası |
| refrigerator | Buzdolabı | Ankastre (dolap içinde) |
| bed | Yatak (ilişki kuralları için) | — |

## Kurallar

1. Kutu, nesnenin **görünen** kısmını sıkı sarar. Görünmeyen kısmı tahmin etme.
2. Nesnenin yarıdan azı görünüyorsa veya 20×20 pikselden küçükse etiketleme; nota "kısmi" yaz.
3. Yan yana duran aynı nesneleri tek tek etiketle (iki komodin = iki kutu).
4. Kararsız kaldığın nesneyi etiketleme; nota yaz. Kararsızlık listesi yönergeyi günceller.
5. Sabitleme, ağırlık, malzeme etiketlenmez: görüntüden doğrulanamaz.
6. Model kutusu yanlış sınıftaysa sınıfı düzelt; yanlış yerdeyse sil ve yeniden çiz.
7. Kesikli kutular görsel modelin reddettikleridir; doğruysa tıkla ve geri al.
8. Her görseldeki tüm hedef nesneler etiketlenmeden **Onayla** deme: eksik etiket recall ölçümünü bozar.

## Sürüm

Yönerge değişirse sürümü artır ve `labels.json` içindeki etkilenen görselleri yeniden kontrol et.
