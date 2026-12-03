# UML class diagram

`class-diagram.svg` is the class diagram for Report Section 2.1. It is a hand-written SVG with no scripts, fonts or images, so it opens in any browser and prints cleanly. It shows every class and interface under `src/main/java/my/um/fop`, grouped by package (model, repository, service, exception, http, ai, cli, util, root), with the key fields and methods of each. Nested types are listed inside their owning class.

Legend:
- Solid line with hollow triangle: generalization (`extends`).
- Dashed line with hollow triangle: realization (`implements`).
- Solid line with filled diamond: composition (`LedgerState` owns five `RecordTable`s, multiplicity 5).
- Dashed line with open arrow: dependency (uses).
- Italic names: abstract classes and methods. Underlined members: static. `+` public, `#` protected, `-` private, `…` trimmed.

To export a PNG or PDF, open the SVG in a browser and take a screenshot, or print to PDF (landscape, scale to fit). The diagram is 2400 by about 1800 px.
