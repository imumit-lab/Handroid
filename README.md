[README.md](https://github.com/user-attachments/files/37063082/README.md)
# Handroid

*[Türkçe açıklama aşağıda](#türkçe)*

A video converter for Android. It re-encodes videos to H.264, H.265 and AV1 on the phone. Still in development.

## Features

- **Simple mode:** built-in and user-saved presets
- **Adaptive mode:** target bitrate based on the source bitrate and codec; "visually lossless" or compression by percentage
- **Detailed settings:** MP4, MKV, WebM; resolution, frame rate, RF or bitrate, video and audio filters
- Software and hardware (MediaCodec) encoding, with hardware H.265 10-bit on supported devices
- Multiple videos, queue, estimated size and remaining time
- Keeps date and metadata
- Turkish and English interface; black, gray and light themes

On Android 10 and later, output is saved to `Movies/Handroid`.

## Requirements

- Android 8.0 (API 26) or later
- arm64-v8a processor

## Building

1. Build the FFmpeg package with `ffmpeg.yml` (GitHub Actions).
2. Put `ffmpeg-kit-next-9.1.0.aar` into `app/libs/`.
3. Open the project in Android Studio and build.


## Known limitations

- The estimated size is approximate. In software RF mode especially, it can differ considerably from the real result.
- "Visually lossless" is not mathematically lossless.
- Preset import and export do not work yet.
- Some animations still have rough edges.
- `mov_text` subtitles in MP4 files may not copy into MKV.

## Future versions

- **Software H.265 (x265) may be removed.** The patent situation of H.265 is a risk for distribution. If removed, H.265 will only be available through the device's hardware encoder, where supported.
- **More optimization is possible,** especially software encoding speed (ARM/NEON acceleration and core usage) and animations.
- HandBrake-compatible preset import and export
- Remembering the last settings
- Separate layouts for tablets

## Credits

The bottom dock and setting cards are adapted from OpenStream (MIT, Ivor).

<details>
<summary>OpenStream MIT License</summary>

    MIT License
    
    Copyright (c) 2026 Ivor
    
    Permission is hereby granted, free of charge, to any person obtaining a copy
    of this software and associated documentation files (the "Software"), to deal
    in the Software without restriction, including without limitation the rights
    to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
    copies of the Software, and to permit persons to whom the Software is
    furnished to do so, subject to the following conditions:
    
    The above copyright notice and this permission notice shall be included in all
    copies or substantial portions of the Software.
    
    THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
    IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
    FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
    AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
    LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
    OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
    SOFTWARE.

</details>

## License

GPL-3.0. The license text should be in the `LICENSE` file.

FFmpeg, x264, x265, SVT-AV1, libvpx, dav1d, Opus, LAME and Vorbis are subject to their own licenses.

---

## Türkçe

Android için video dönüştürücü. Videoları telefonda H.264, H.265 ve AV1 olarak yeniden kodlar. Geliştirme aşamasındadır.

### Özellikler

- **Basit mod:** hazır ve kullanıcının kaydettiği ön ayarlar
- **Uyarlanabilir mod:** kaynağın bit hızı ve kodeğine göre hedef bit hızı; "kayıpsız görünüm" ya da yüzde ile sıkıştırma
- **Ayrıntılı ayarlar:** MP4, MKV, WebM; çözünürlük, kare hızı, RF ya da bit hızı, video ve ses filtreleri
- Yazılım ve donanım (MediaCodec) kodlama, desteklenen cihazlarda donanımsal H.265 10 bit
- Birden fazla video, kuyruk, tahmini boyut ve kalan süre
- Tarih ve metadata koruma
- Türkçe ve İngilizce arayüz, koyu, gri ve açık tema

Çıktılar Android 10 ve üzerinde `Movies/Handroid` klasörüne kaydedilir.

### Gereksinimler

- Android 8.0 (API 26) ve üzeri
- arm64-v8a işlemci

### Derleme

1. FFmpeg paketini `ffmpeg.yml` (GitHub Actions) ile derle.
2. `ffmpeg-kit-next-9.1.0.aar` dosyasını `app/libs/` klasörüne koy.
3. Projeyi Android Studio ile aç ve derle.


Kullanılan sürümler: FFmpegKitNext 9.1.0, FFmpeg 9.1, x265 4.2, SVT-AV1 4.3.1, AGP 9.5.3, Kotlin 2.2.10.

### Bilinen sınırlamalar

- Tahmini boyut yaklaşık bir değerdir. Özellikle yazılım RF modunda gerçek sonuçtan belirgin biçimde sapabilir.
- "Kayıpsız görünüm" matematiksel olarak kayıpsız değildir.
- Ön ayar içe ve dışa aktarma henüz çalışmıyor.
- Bazı animasyonlarda pürüzler var.
- MP4 içindeki `mov_text` altyazılar MKV'ye kopyalanamayabilir.

### Gelecek sürümler

- **Yazılımsal H.265 (x265) kaldırılabilir.** H.265'in patent durumu yayımlama açısından risk taşıyor. Kaldırılırsa H.265 yalnızca cihazın desteklediği donanım kodlayıcıyla kullanılabilecek.
- **Daha fazla optimizasyon yapılabilir.** Özellikle yazılım kodlama hızı (ARM/NEON hızlandırmaları ve çekirdek kullanımı) ile animasyonlar iyileştirilebilir.
- HandBrake ön ayarlarıyla uyumlu içe ve dışa aktarma
- Son ayarların hatırlanması
- Tabletler için ayrı arayüz düzenleri

### Lisans

GPL-3.0. Lisans metni `LICENSE` dosyasında yer almalıdır.

FFmpeg, x264, x265, SVT-AV1, libvpx, dav1d, Opus, LAME ve Vorbis kendi lisanslarına tabidir. Alt panel ve ayar kartları OpenStream'den (MIT, Ivor) uyarlanmıştır.
