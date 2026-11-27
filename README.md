# XPrint Fiş – Android için Xprinter ağ (IP) fiş yazdırma

Xprinter termal fiş yazıcılarına (58 mm / 80 mm, ağ kartlı modeller: XP-Q80, XP-Q200, XP-58IIH LAN, XP-T80 vb.)
yerel ağ üzerinden **IP:9100 (RAW / ESC-POS)** ile yazdırır.

## Özellikler
- **Diğer uygulamalardan yazdırma:** Android yazdırma servisi olarak kaydolur. Herhangi bir uygulamada
  *Yazdır* dediğinizde yazıcı listesinde **«XPrint Fiş (Xprinter)»** servisi ve eklediğiniz yazıcılar görünür
  (Chrome, PDF görüntüleyici, galeri, Word/Excel, web tabanlı POS programları …).
- **Paylaş menüsü:** Metin, resim veya PDF paylaşırken **«XPrint Fiş ile yazdır»** seçeneği çıkar.
- **Birden çok yazıcı:** Her yazıcının kendi adı, IP'si ve ayarları olur.
- **Ağda otomatik arama:** Telefonun bağlı olduğu ağda port 9100 açık yazıcıları bulur
  (Xprinter fabrika IP'si 192.168.123.100 da denenir).
- **Xprinter ayarları:**
  - Kağıt: 58 mm (384 nokta) / 80 mm (576 nokta), satır başına karakter
  - Resim modu: Türkçe ve Azərbaycan harfleri (ə ğ ş ı ç ö ü, ₼ ₺) kod sayfasından bağımsız, her zaman doğru basılır
  - Metin modu + kod sayfası seçimi (PC857 Türkçe, PC437, WPC1252, PC866, WPC1251, PC850)
  - Çince (Kanji) modunu kapatma (FS .) — Xprinter'larda bozuk karakter sorununun çözümü
  - Koyuluk eşiği, logo/fotoğraf için dithering
  - Otomatik kesici, kesmeden önce boş satır, para çekmecesi açma, bip sesi
  - Durum kontrolü (bağlantı, hazır/hata, kağıt bitti/azaldı)
  - **Yazıcının IP adresini telefondan değiştirme** (deneysel, Xprinter ağ komutu)
  - Test fişi

## APK nasıl alınır?

### Yol 1 – GitHub (bilgisayarda Android Studio gerekmez)
1. GitHub'da yeni bir depo açın ve bu klasörün içeriğini yükleyin.
2. **Actions** sekmesinde «APK Derle» otomatik çalışır (~5 dk).
3. Bittiğinde çalışmanın sayfasında **Artifacts → XPrintFis-apk** indirin, zip'in içindeki
   `app-debug.apk` dosyasını telefona atıp kurun (bilinmeyen kaynaklara izin verin).

### Yol 2 – Android Studio
Klasörü Android Studio ile açın → *Build → Build APK(s)*.

## Telefonda kurulum
1. Uygulamayı açın → **Ağda yazıcı ara** (veya **+ Yazıcı ekle** ile IP'yi elle girin).
2. Kağıt genişliğini seçin, **Test fişi** ile deneyin, **Kaydet**.
3. **Android yazdırma ayarlarını aç** → *XPrint Fiş (Xprinter)* servisini **AÇIK** yapın.
   (Samsung: Ayarlar → Bağlantılar → Diğer bağlantı ayarları → Yazdırma)
4. Artık herhangi bir uygulamada *Yazdır* → yazıcı olarak Xprinter'ınızı seçin.
   Kağıt boyutu otomatik olarak 58/80 mm rulo gelir.

## Xprinter ipuçları
- **IP'yi öğrenmek:** Yazıcıyı kapatın, **FEED** tuşuna basılı tutarak açın; çıkan test sayfasında IP yazar.
- **Fabrika IP'si genelde 192.168.123.100'dür.** Modeminiz başka bir aralıktaysa (örn. 192.168.1.x)
  yazıcıyı bulamazsınız. Çözüm: yazıcı ayarlarında *Yazıcı IP'sini değiştir* (telefon geçici olarak
  yazıcıyla aynı aralığa erişebiliyorsa) veya Xprinter'ın bilgisayar aracı (Printer Tool / Net Config) ile
  IP'yi modeminizin aralığına alın.
- Harfler bozuk çıkıyorsa: **Resim modu** açık olsun, *Çince modunu kapat* işaretli kalsın.
- Baskı soluksa *Koyuluk eşiğini* artırın (160–180), çok kalınsa azaltın.
- Modemde yazıcıya **sabit IP / DHCP rezervasyonu** verin ki IP değişmesin.

## Başka programlardan doğrudan yazdırma (geliştiriciler için)
**Web / tarayıcı POS:** `window.print()` çağrısı Android yazdırma ekranını açar, XPrint Fiş seçilir.
Fiş sayfasını `@page { size: 80mm auto; margin: 0 }` ile hazırlarsanız çıktı en iyi olur.

**Tek tıkla bağlantı (sessiz yazdırma):**
```
xprintfis://print?text=<URL-encoded metin>&printer=<Yazıcı adı>
xprintfis://print?b64=<URL-safe base64 ESC/POS verisi>
```

**Android Intent:**
```java
Intent i = new Intent("com.xprint.fis.PRINT");
i.putExtra("text", "Fiş metni...");          // veya "escpos_base64"
i.putExtra("printer_name", "Kasa Xprinter");  // isteğe bağlı
startActivity(i);
```
Yazıcı adı verilmezse tek yazıcı varsa ona, birden çoksa seçim penceresi açılır.

## Teknik
- Java, harici kütüphane yok, minSdk 26 (Android 8.0+), targetSdk 34
- `XPrintService` – Android PrintService (PDF → 203 dpi raster → GS v 0)
- `EscPos` – komutlar, raster dönüştürme, kod sayfaları, Xprinter IP komutu
- `PrinterClient` – TCP 9100 gönderim, DLE EOT durum sorgusu, ağ tarama
- `ShareActivity` – paylaş / intent / URL şeması
