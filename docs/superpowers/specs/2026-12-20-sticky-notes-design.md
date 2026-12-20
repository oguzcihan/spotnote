# Sticky note: PDF'deki bir parta özel, kalemle yazılan not

Durum: onay bekliyor

**[Karar: kullanıcı]** kullanıcının söylediği ya da seçtiği, **[Öneri]** bizim doldurduğumuz ve itiraz edilebilecek noktadır.

## Amaç

Student Book gibi bir PDF'te bir partı seçip o partın sorularını kalemle cevaplamak, sonra o parta dönünce cevabı hemen bulmak. Kitaptaki boşluklar dar. Uygulamadaki not defteri PDF'in tamamına bağlı, kartlara ise yalnızca klavyeyle yazılıyor.

- Cevaplar kalemle yazılır. **[Karar: kullanıcı]**
- Özellik uygulamanın içindedir ve sticky note gibi davranır; ayrı bir defter veya kütüphane dosyası değildir. **[Karar: kullanıcı]**
- Sticky açılıp kapanır (yaklaşım A). **[Karar: kullanıcı]**

## Kapsam dışı

- PDF dışa aktarımına sticky'ler girmez.
- Sticky içine klavyeyle yazı, resim veya bant (tape) eklenmez.
- Bir sticky birden çok sayfaya yayılan bir parta bağlanamaz.
- El yazısı aranmaz.
- Mevcut kartlar ve not defterleri değişmez, sticky'ye dönüştürülmez.

## Olmaması gerekenler

- Kapalı sticky kitabın metnini örtmemeli.
- Yazılmış mürekkep hiçbir durumda kaybolmamalı veya yer değiştirmemeli.
- Sticky açıkken kitaptaki yazma hissi yavaşlamamalı.

## Yaklaşımlar

| | Artısı | Eksisi |
|---|---|---|
| **A. Açılıp kapanan sticky (seçilen)** | Kitabı örtmez, rahat yazı boyutu, bir sayfada çok part | Cevabı görmek için bir dokunuş |
| B. Sayfanın üstünde hep açık duran sticky | Cevap hep görünür, yapması kolay | Metni örter, yazı alanı dar |
| C. Her parta ayrı defter dosyası | Mevcut defter altyapısı | Kullanıcı ayrı defter değil, sticky istedi |

## Davranış

### Ekleme
1. Clip ile part çerçevelenir. Çerçeve ekranda kalır ve yanında küçük bir menü çıkar: **Sticky note**, **To cards**, **✕**. Bugün Clip doğrudan kart oluşturuyor; kart için artık bir dokunuş fazla gerekir. **[Öneri]**
2. Ya da metin seçilir ve seçim menüsünden **Sticky note** denir. Part, seçili satırları çevreleyen alandır.
3. Sticky hemen açılır ve son kullanılan kalem ele gelir, yani doğrudan yazılabilir.
4. Adı partın ilk satırından gelir (en çok 40 karakter). Alanda metin yoksa "Sticky · p. 24" olur. Sonradan değiştirilebilir.

### Sayfadaki işaret
- Partın sağ üst köşesinde, notun renginde küçük bir ikon durur. Sayfayla birlikte kayar ama yakınlaştırınca büyümez. Çakışan ikonlar alt alta dizilir.
- Parmakla veya kalemle dokununca not açılır. Kalemin ikona dokunması sayfaya çizgi bırakmaz.
- Partın çerçevesi yalnızca notu açıkken ince çizgiyle görünür; kitap temiz kalır. **[Öneri]**

### Açık sticky
```
┌ 🟨 Part 2 · p. 24      ⋮  ✕ ┐   başlık: sürükle = taşı
│ 1) She lives in London      │
│ 2) Her brother ________     │   parmak = kaydır, kalem = yaz
│                           ◢ │   köşe = boyutlandır
└─────────────────────────────┘
```
- Partın yanında, daha çok boş yer olan tarafta açılır ve ekranın dışına taşmaz. Son kullanılan boyut hatırlanır, konum her açılışta parta göre seçilir. **[Öneri]**
- Aynı anda tek sticky açıktır; başka bir ikona dokununca öncekinin yerine o açılır. **[Öneri]**
- **Sayfa çevrilince açık kalır.** Böylece önceki sayfadaki metne bakarken cevap yazılabilir. Başlıktaki ada dokununca partın sayfasına dönülür. Başka belgeye veya kütüphaneye geçince kapanır. **[Öneri]**
- Kâğıt silik çizgilidir. Yazı alta yaklaşınca, kalem kalktıktan sonra aşağı doğru uzar; yazılanın yeri değişmez.
- Pencere genişletilince kâğıt ve yazı orantılı büyür, satırlar yeniden dizilmez.
- `⋮` menüsü: Rename, 5 renk (sarı, pembe, mavi, yeşil, turuncu), Delete.
- Kitap gece veya sepya modundayken de not kendi renginde kalır. **[Öneri]**
- Geri tuşu önce açık sticky'yi kapatır.
- Hiç yazılmadan kapatılan yeni sticky sessizce silinir. **[Öneri]**

### Araçlar
- Kalemler, marker, şekil, silgi ve lasso çalışır. Karalayarak silme, düz çizgi ve basınç ayarları sayfadakiyle aynıdır.
- Clip, metin seçimi, metin kutusu ve bant sticky içinde bir şey yapmaz.
- Geri al / yinele son dokunulan yere uygulanır: sticky'ye yazdıysan sticky'de, kitaba yazdıysan kitapta. Sticky'nin geçmişi kapanınca biter.

### Liste
- Yan panele **Sticky notes** sekmesi eklenir: yalnızca o PDF'in notları, sayfa sırasıyla; renk, ad ve sayfa numarası.
- Dokununca o sayfaya gidilir ve not açılır. Liste boşsa nasıl ekleneceği yazar.

### Silme ve yedek
- Sticky silmek onay ister ve geri alınamaz. PDF değişmez.
- Belge kütüphaneden silinince sticky'leri de silinir.
- Sticky'ler yedeğe dahildir, eski yedekler açılmaya devam eder.

### Nerede çalışır
- Okunan ana belgede çalışır; bu PDF de olabilir, not defteri de. Bölünmüş ekranın ikinci tarafında sticky gösterilmez ve eklenmez, orada Clip bugünkü gibi doğrudan karta gider. **[Öneri]**

## Teknik kısıtlar

- **Veri:** Yeni `sticky_notes` tablosu (`stickyId`, `documentId`, `pageIndex`, part dikdörtgeni, ad, renk, kâğıt yüksekliği, oluşturma zamanı). Şema 4 → 5, yalnızca ekleyen bir migration.
- **Mürekkep:** `page_strokes` tablosunda `documentId = stickyId`, `pageIndex = 0` ile saklanır. `FXSK` biçimi değişmez. Belge silinirken sticky çizgileri aynı işlem içinde silinmelidir, yoksa sahipsiz kalırlar.
- **Kalem yüzeyi:** `PdfInkPageView` yeniden kullanılır; PDF görüntüsü olmadan çalışabiliyor. İkinci bir çizim motoru yazılmaz.
- **Kaydırma:** `PageViewportTransform` bugün sayfanın tamamını sığdırıp ortalıyor ve yakınlaştırılmamışken kaydırmıyor. Sticky için genişliğe sığdıran, üste yaslı, dikey kaydırılabilir bir kip gerekir. Mevcut sayfaların davranışı değişmez.
- **Uzama:** `bindPage` sayfa boyu değişince görünümü sıfırlıyor. Kâğıt uzarken kaydırma konumu korunmalı, çizgi sürerken uzama yapılmamalıdır.
- **Islak mürekkep katmanı:** Sticky, okuyucudan ve yüzen notlardan sonra yerleştirilir; dokunuşları alta geçirmez. Katman sabit boyutlu kalır (spec 3.10) ve yalnızca sticky açıkken vardır.
- **Kayıt:** Bekleyen çizgiler kapanışta, sticky değişiminde ve uygulama arka plana geçerken yazılır.
- `SidePanelTab`, geri alma hedefi ve `BackHandler` sticky'yi tanımalıdır. `spec.md` güncellenir.

## Doğrulama

- Saf mantık (konumlandırma, uzama, ad üretme, ikon dizme, yeni görünüm kipi) `:core:domain` içinde JVM testleriyle.
- Robolectric: 4 → 5 geçişi eski veriyi korur; belge silinince sticky ve çizgileri gider; yedekle/geri yükle sticky'yi korur; sticky'ye yazılan kitaba düşmez; geri alma doğru yere uygulanır.
- Tablette elle: kalem ucu hizası, uzarken kayma olmaması, okuyucu + yüzen not + sticky birlikteyken akıcılık. Ekrandaki üçüncü ıslak mürekkep katmanı en büyük risktir, bu yüzden planın başında denenmelidir.

## Uygulayana bırakılanlar

Kesin ölçüler, renk tonları, ikon çizimi, uzama adımı, sınıf ve dosya bölünmesi.
