# Artwork

Generators for the SVGs in `src/main/resources/static/img/`:

- `guilloche.py`: header and sidebar linework, a tile that repeats horizontally.
  `python3 guilloche.py ../../../src/main/resources/static/img/guilloche.svg`
- `seal.py`: the scalloped seal, as alpha masks coloured by CSS: `seal-valid` (check), `seal-void` (cross), `seal-unknown` (question mark). With a second argument it also writes the demo logo used by the dev and test configuration (`tawqi.branding.logo`).
  `python3 seal.py ../../../src/main/resources/static/img ../../../docker/branding/tawqi.svg`

Typeface: Plus Jakarta Sans (Tokotype), SIL Open Font License, latin subset, weights 400 to 800, in `src/main/resources/static/fonts/` with `OFL.txt`.
