# Emoji data

`generate_emoji_data.py` builds `app/src/main/assets/emoji/emoji.tsv`, the list behind the
keyboard's emoji panel: categories, skin tone variants and search keywords in Spanish and English.

The inputs are public Unicode files. Download them into an empty folder (they are not stored in
the repository), then run the script with that folder and the output file:

- `emoji-test.txt` from https://unicode.org/Public/emoji/latest/emoji-test.txt
- `es.json`, `es-419.json`, `en.json` from
  `unicode-org/cldr-json`, folder `cldr-json/cldr-annotations-full/annotations/<lang>`
- `derived-es.json`, `derived-es-419.json`, `derived-en.json` from the same repository, folder
  `cldr-json/cldr-annotations-derived-full/annotationsDerived/<lang>`, renamed as listed

```powershell
python -I tools/emoji/generate_emoji_data.py <input folder> app/src/main/assets/emoji/emoji.tsv
```

The data comes from the Unicode Consortium and is used under the Unicode License v3
(https://www.unicode.org/license.txt).
