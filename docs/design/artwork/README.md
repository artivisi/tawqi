# Artwork

Generators for the SVGs in `src/main/resources/static/img/`:

- `guilloche.py`: header and sidebar linework, a tile that repeats horizontally.
  `python3 guilloche.py ../../../src/main/resources/static/img/guilloche.svg`
- `seal.py`: the scalloped seal, as alpha masks coloured by CSS: `seal-valid` (check), `seal-void` (cross), `seal-unknown` (question mark), `seal-mark` (no mark, header brand).
  `python3 seal.py ../../../src/main/resources/static/img`

Typeface: Plus Jakarta Sans (Tokotype), SIL Open Font License, latin subset, weights 400 to 800, in `src/main/resources/static/fonts/` with `OFL.txt`.
