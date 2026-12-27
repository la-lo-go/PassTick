# Document text recognition

An imported photo or PDF fills the type, title, date, time, and place of the pass. The user can correct each value in the import review.

## How it works

1. `DocumentOcr` reads the text of the photo, or of the first PDF page, with two PP-OCRv6 small models. One model finds the lines and the other model reads them.
2. A PDF with a text layer uses that text, because it is exact. The recognized text then gives only the size of the letters, which shows the title.
3. `DocumentTextParser` finds the values with fixed rules. It prefers no value to a doubtful value.
4. The code of a boarding pass wins over the text.

If a device cannot run the models, the import continues without the text of the image.

## Models

The files are in `android/src/main/assets/ocr`. They come from PaddleOCR (Apache License 2.0) without changes. `characters.txt` is the character list from the configuration of the recognition model.

| File | Source | SHA-256 |
| --- | --- | --- |
| `detection.onnx` | [PP-OCRv6_small_det_onnx](https://huggingface.co/PaddlePaddle/PP-OCRv6_small_det_onnx) | `d73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e` |
| `recognition.onnx` | [PP-OCRv6_small_rec_onnx](https://huggingface.co/PaddlePaddle/PP-OCRv6_small_rec_onnx) | `5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634` |

## Decisions

- ONNX Runtime stays below version 1.29. Later versions add telemetry and the INTERNET permission. The manifest also removes that permission.
- The APK contains the models, so the app needs no download. The universal release APK grows from about 7 MB to about 67 MB.
- The build compresses the native libraries and does not compress the models. The app maps the models from the APK.

## Limits

- The recognition does not read a page that is on its side or upside down.
- Only the first page of a scanned PDF is read.
- A document without clear words, such as the name of a venue, can leave a value empty.
