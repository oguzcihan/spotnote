# Sticky note işaretini taşıma ve PDF'e ekleme

**Durum:** Yol A onaylandı (2026-12-20). `2026-12-20-sticky-notes-design.md` içindeki "PDF dışa aktarımına sticky'ler girmez" kararının yerine geçer.

## Neden
İşaret partın köşesinde kitabın yazısını kapatabiliyor. PDF başka birine gönderilince sticky'lerdeki el yazısı gitmiyor.

## Yollar
- **A (seçildi):** sayfada simge, PDF'in sonunda el yazılı not sayfası, iki yönlü bağlantı. El yazısı aynen kalır, kitabın sayfa numaraları değişmez; her not bir sayfa ekler.
- **B:** açık not kâğıdı sayfanın üstünde. Kitabın yazısını kapatır.
- **C:** standart sticky kutucuğu. Yalnızca klavye yazısı taşır; el yazısını metne çevirmek gerekir, hatalı olabilir.

## Taşıma
- İşarete basılı tutulur, sonra sürüklenir; kalem veya parmak. Kısa dokunuş notu açar.
- Kalem kullanılırken parmak (dayanan el) işareti oynatmaz; sürükleme sırasında kalem yaklaşırsa işaret yerine döner.
- İşaret aynı sayfada kalır, sayfanın dışına bırakılırsa kenarına alınır. Yer PDF noktası olarak saklanır; part, çerçevesi ve pencerenin yeri değişmez.
- Çakışan işaretler bugünkü gibi alt alta dizilir.

## Dışa aktarma
- **⋮ → Export annotated PDF**; orijinal dosyaya dokunulmaz.
- Üzerinde yazı olan her not için sona bir sayfa eklenir: kâğıt rengi ve çizgileri, notun adı, el yazısı, "Back to p. N". Sayfa, notun ait olduğu sayfa kadar geniştir.
- Simge, işaretin durduğu yerde 20 pt olarak çizilir ve not sayfasına bağlanır.
- Yazısı olmayan notlar eklenmez. Gönderilen PDF FlexNote'ta açılınca notlar okunur ama düzenlenemez.
