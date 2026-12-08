# Bundled fonts

Used by RCX - Live TV+ (RCX-TV). Inter is the UI font; Anek Devanagari covers Hindi.

`android/app/src/main/res/font/rcx_text_*.ttf` (regular, medium, semibold, bold) merge two open typefaces per weight:

- **Inter 4.0** (`OFL-Inter.txt`, https://github.com/rsms/inter), Copyright The Inter Project Authors, SIL OFL 1.1.
  Static instances subset to Basic Latin, Latin-1, common punctuation and currency (including the rupee sign).
- **Anek Devanagari** (`AnekDevanagari-OFL.txt`, https://github.com/EkType/Anek), Copyright 2021 The Anek Project Authors,
  SIL OFL 1.1. Static instances at weights 400/600/700, subset to the Hindi letters of the Devanagari block
  (`anek_devanagari_*.ttf`). Medium uses the 400 Devanagari glyphs.

Compose picks a font per weight, not per character, so Latin and Devanagari are merged into one file per weight and
Hindi never falls back to a different system font. `rcx_num_bold.ttf` is Inter Display Bold, Latin only, used with the
`tnum` (tabular figures) feature for clocks and channel numbers.

`build_inter.py` rebuilds all five files with fontTools (`pip install fonttools brotli`) from the Inter release zip
(`extras/ttf`). The subset and merged files are modified versions and keep the original licences.
