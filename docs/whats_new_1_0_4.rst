====================
What is new in 1.0.4
====================

myIGV **1.0.4** builds on the 1.0.3 feature set and on upstream IGV 2.19.8.
This chapter describes the additions and changed behaviour that are new in
1.0.4, grouped by the part of the user interface they live in.  For the
earlier additions see :doc:`whats_new`; for stock IGV concepts use the
`official IGV desktop documentation <https://igv.org/doc/desktop/>`_.

Search and Circular View zoom
-----------------------------

* Searching a single gene or locus zooms the Circular View ring to the
  resolved interval, including the flanking padding configured for search
  (default 2000 bp).  The interval is the one resolved for the linear view.
* Single-chromosome zoom and ``All`` zoom are stored separately.  Returning
  to ``All`` no longer magnifies the last single-gene interval across a
  chromosome sector; each chromosome keeps its full length in the ``All``
  ring.
* If you zoomed a sector inside ``All`` and want the full ring back, use
  ``View options ▾ → Reset zoom``.

See :doc:`gene_search` for the search box itself and :doc:`circular_view_options`
for the Circular View options menu.

Circular View drawing and legends
---------------------------------

Signal bars
~~~~~~~~~~~

BigWig and bedGraph tracks drawn as bars in the Circular View now follow one
continuous stepped outline around the arc instead of one wedge per bin.  The
stepped outline removes the radial stripes that appeared where neighbouring
sectors met.  Zero values and missing regions stay blank, and positive and
negative signals are separated at the zero line.  The on-screen ring and the
PNG, SVG and PDF exports all use this same drawing.

Per-layer visibility, lock, rename and legend position
~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~

``Project ▾ → Layers and legends…`` opens the ``Layers and legends`` dialog
with one row per Circular View entry (imported layers and ordinary tracks):

.. list-table:: Columns in ``Layers and legends``
   :header-rows: 1
   :widths: 16 84

   * - Column
     - Meaning
   * - ``Show``
     - Checkbox.  Unticked entries are hidden in the ring.  The buttons
       ``Show selected`` and ``Hide selected`` set the checkbox for the
       selected rows.
   * - ``Lock``
     - Imported layers only.  A locked layer cannot be renamed or hidden
       until it is unlocked.  A locked row edits only its ``Lock`` checkbox.
   * - ``Type``
     - Read-only entry type: ``Hi-C``, ``Track``, or the imported layer kind.
   * - ``Name``
     - Display name.  Clearing the cell keeps the current name.
   * - ``Legend``
     - Hi-C tracks and heatmap layers only: ``Inherit`` (default), ``TOP_LEFT``,
       ``TOP_RIGHT``, ``BOTTOM_LEFT``, ``BOTTOM_RIGHT`` or ``NONE``.

``Inherit`` uses the default of that entry: the track's own legend position
for a Hi-C track, or the Circular View heatmap legend position for a heatmap
layer.  The other values put the legend in that corner; ``NONE`` hides that
entry's legend only.  The heatmap legend master switch remains in charge: in
the heatmap layer's context menu, ``Show heatmap legend`` turns heatmap
legends on or off for all heatmap layers, and ``Legend position`` sets the
position they inherit (``TOP_RIGHT`` initially).  The dialog lists the enum
constants in upper case; the Hi-C track's own ``Color legend`` submenu shows
the same choices as ``Top left``, ``Top right``, ``Bottom left``, ``Bottom
right`` and ``None``.  Ring legend overrides affect only the Circular View
and are stored in the circular project.  See :doc:`circular_heatmap` for the
heatmap legend details.

Saving and restoring circular work
~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~

* **Complete session.**  ``Project ▾ → Save complete session…`` (or
  ``File → Save Session...``) writes one session XML that contains the IGV
  session, the circular layers and imported circular data, layer order,
  styles, zoom, visible windows and the active view mode.  Open it with
  ``Project ▾ → Open complete session…`` or ``File → Open Session...``; IGV
  reloads the tracks.  The XML stores data paths, so the original data files
  and genome must still be reachable when the session is opened.
* **Circular project only.**  ``Project ▾ → Save circular project…`` writes a
  standalone JSON file of the circular settings and layers.  To restore it,
  first load the same genome and the corresponding ordinary tracks, then use
  ``Project ▾ → Open project or template…``.  JSON files written by older
  versions are still accepted.
* **Style template.**  ``Project ▾ → Save style template…`` keeps only style
  settings and the identifiers needed to match ordinary tracks.  The centre
  title, chromosome order, sector gap and Hi-C colour scale can be adjusted:
  the default is a shared colour scale, and after choosing an independent
  scale per sector you can no longer compare values across sectors by colour
  alone.
* Both session XML and circular JSON may contain annotation content and file
  paths; review them before sharing.

Relinking moved files
~~~~~~~~~~~~~~~~~~~~~

When a local session XML that contains a circular project is opened and some
referenced local files have moved, the ``Missing session files`` dialog
appears:

#. select a missing path in the list;
#. click ``Locate selected file…`` and choose its replacement file;
#. repeat for the remaining rows (resolved rows show ``old → new``);
#. click ``Use replacements`` to open with the chosen files, or
#. ``Keep original paths`` to open without replacing anything.

Confirm that the replacement matches the original sample and its index.
Replacements apply to this open only; save a new session XML to keep the new
paths.  Resources you skip may remain unavailable.  Remote files and paths
that are not local files are not listed.

See :doc:`circular_view_options` and :doc:`circular_export` for the rest of
the Circular View.

Figure Designer
---------------

``View → Figure Designer…`` opens a separate figure workspace.  It builds one
or many panels from the tracks and regions you choose without moving the
main IGV view.

Building a figure
~~~~~~~~~~~~~~~~~

.. list-table:: Figure Designer workflow
   :header-rows: 1
   :widths: 22 78

   * - Step
     - What to do
   * - Choose tracks
     - Tick tracks in the list.  The list contains data, feature, Hi-C and
       interaction (BEDPE) tracks.  Use ``↑`` / ``↓`` to reorder, ``All`` /
       ``None`` to select or clear.  When two tracks form an A/B pair, the
       track higher in the list is A.  The status line reads ``A and B follow
       the selected tracks' top-to-bottom order.``
   * - Enter regions
     - The ``Regions`` tab takes one gene or interval per line, for example
       ``chr1:10000001-20000000``, and also accepts several tokens per line
       separated by spaces, commas or semicolons.  ``Import…`` loads a
       tab-separated BED file into the box; ``Clear`` empties it.  Interval
       text uses 1-based closed coordinates, BED rows use 0-based half-open
       coordinates.  BED column 4 is used as the panel title and column 6
       (``-``) marks a negative-strand region.  Lines starting with ``#`` or
       ``track`` are ignored.
   * - Set the layout
     - Use the ``Layout`` tab, or one of the two paper presets.
   * - Shape the data
     - ``Signals``, ``Hi-C`` and ``Genes & loops`` tabs hold the drawing and
       data options described below.
   * - Preview and export
     - ``Preview`` draws a thumbnail in the dialog; ``Export grid…`` writes
       the whole grid; ``Batch…`` writes one file per region into a new
       subfolder of the chosen directory.  ``Save settings…`` and
       ``Load settings…`` store and reload the form.

Alignment and strand
~~~~~~~~~~~~~~~~~~~~

``Align`` is ``REGION`` (default), ``TSS`` or ``TES``.  ``REGION`` uses the
whole supplied interval.  ``TSS`` / ``TES`` collapse a region to its
transcription start or end site and require a positive ``Flank (bp)`` (the
default ``0`` is rejected for TSS/TES).  ``Orient by strand`` reverses the
panel left-to-right for negative-strand regions; regions need strand
information for this (BED column 6, or a gene resolved from an annotation).

Layout tab
~~~~~~~~~~

.. list-table:: Layout tab fields
   :header-rows: 1
   :widths: 24 18 18 40

   * - Field
     - Default
     - Range / values
     - Notes
   * - ``85 mm • 1 column``
     - —
     - button
     - Preset: sets ``Units`` to ``mm``, ``Width`` to 85, ``Height (0 auto)``
       to 0, ``DPI`` to 300, ``Columns`` to 1, ``Font size`` to 29, ``Spacing
       (px)`` to 38, ``Row height (px)`` to 175, and ticks ``Panel letters``,
       ``Genomic axis`` and ``Shared ranges``.
   * - ``180 mm • 2 columns``
     - —
     - button
     - Same preset with ``Width`` 180 and ``Columns`` 2.
   * - ``Panel letters``
     - off
     - on / off
     - Adds automatic panel letters ``A``, ``B``, ``C`` … in panel order.
       The presets turn it on.
   * - ``Genomic axis``
     - off
     - on / off
     - Draws a coordinate axis above each panel.  On reversed panels the
       labels run in reverse order (high to low, left to right).  The presets
       turn it on.
   * - ``Title``
     - empty
     - text
     - Figure title drawn above the grid.
   * - ``Columns``
     - ``2``
     - 1–20
     - Panels per row.
   * - ``Spacing (px)``
     - ``24``
     - 0–300
     - Gap between panels, in pixels.
   * - ``Flank (bp)``
     - ``0``
     - 0–50000000
     - Bases added on both sides of each region; must be positive for TSS /
       TES.
   * - ``Align``
     - ``REGION``
     - ``REGION``, ``TSS``, ``TES``
     - Panel anchor as described above.
   * - ``Orient by strand``
     - off
     - on / off
     - Reverses negative-strand panels.
   * - ``Shared ranges``
     - on
     - on / off
     - Uses one Y range for signals and one colour range for Hi-C matrices
       across the panels of the current figure.  Each page of a batch export
       is computed on its own.
   * - ``Font``
     - ``SansSerif``
     - any installed family
     - Panel, title and label font.
   * - ``Font size``
     - ``17``
     - 6–144
     - Font size in pixels.
   * - ``Row height (px)``
     - ``110``
     - 24–1200
     - Height allotted to each track row, in pixels.
   * - ``Width``
     - ``2400``
     - 1–20000
     - Canvas width in the selected units.  Rendered output must be at least
       100 px wide.
   * - ``Height (0 auto)``
     - ``0``
     - 0–20000
     - Canvas height; ``0`` computes the height from the panels.
   * - ``Units``
     - ``px``
     - ``px``, ``mm``, ``cm``, ``inch``
     - Units of ``Width`` and ``Height``.  Physical units are converted with
       the DPI.
   * - ``DPI``
     - ``300``
     - 36–2400
     - Dots per inch for unit conversion and for raster/PDF metadata.
   * - ``Format``
     - ``PNG image``
     - ``PNG image``, ``PNG transparent``, ``TIFF image``, ``SVG vector``,
       ``PDF vector``
     - Output format for ``Export grid…`` and ``Batch…``.

The paper presets start at 300 DPI, but only the paper dimensions are
converted through the DPI: font size, row height and spacing always stay in
pixels, as the field names say.  ``Preview`` is a downscaled thumbnail of at
most 1400 × 2400 px; check small text in the exported file rather than in
the preview.

Signals tab
~~~~~~~~~~~

.. list-table:: Signals tab fields
   :header-rows: 1
   :widths: 24 18 24 34

   * - Field
     - Default
     - Values
     - What it does
   * - ``Style``
     - ``BARS``
     - ``LINE``, ``AREA``, ``BARS``, ``STEP``, ``HEATMAP``, ``OVERLAY``,
       ``MIRROR``
     - Drawing style.  ``OVERLAY`` draws the selected signal tracks on top of
       each other; ``MIRROR`` draws every second track mirrored below the
       baseline.
   * - ``Transform``
     - ``RAW``
     - ``RAW``, ``LOG2P1``, ``LOG10P1``, ``Z_SCORE``, ``MIN_MAX``
     - Per-track value transform.
   * - ``Operation``
     - ``INDIVIDUAL``
     - ``INDIVIDUAL``, ``SUM``, ``A_MINUS_B``, ``RATIO``, ``LOG2_RATIO``,
       ``MEAN``, ``MEDIAN``, ``MEAN_SD``, ``MEAN_SEM``
     - Draw each signal track separately, or combine the selected signal
       tracks into one row (see below).
   * - ``Multiplier``
     - ``1``
     - any finite number
     - Scales the transformed values.
   * - ``Smooth radius``
     - ``0``
     - 0–200
     - Moving-average radius in samples; ``0`` is off.
   * - ``Pseudocount``
     - ``1``
     - ≥ 0
     - Added before the logarithm in ``LOG2_RATIO``.
   * - ``Signal colors``
     - ``SINGLE``
     - ``SINGLE``, ``OKABE_ITO``, ``PAIRED``, ``GRAYS``
     - Assigns colours to signal tracks in selected-track order.
       ``SINGLE`` keeps each track's existing colour.  The other sequences
       cycle through their palettes.
   * - ``Signal bins``
     - ``800``
     - 1–20000
     - Upper limit on the number of samples per region.  A larger number
       cannot recreate detail that is missing from the source data.

New in 1.0.4, ``BARS`` is the default style for Figure Designer and for the
command-line renderer.  Adjacent bars are filled as one stepped outline, so
zoomed previews and exported files no longer show vertical stripes; the
original bins, zero values and missing regions are preserved.  If a settings
file names a ``Style``, that style is used instead of the default.

Signal operations
~~~~~~~~~~~~~~~~~

``Operation`` values other than ``INDIVIDUAL`` combine selected signal tracks
and require:

* at least one signal (data) track selected;
* ``Transform = RAW``, ``Smooth radius = 0`` and ``Multiplier = 1`` (otherwise
  the figure is rejected with a message saying so);
* for ``A_MINUS_B``, ``RATIO`` and ``LOG2_RATIO``, exactly two signal tracks,
  with A above B in the selected-track order.

``SUM``, ``MEAN``, ``MEDIAN``, ``MEAN_SD`` and ``MEAN_SEM`` combine any
number of signal tracks per sample; missing samples are ignored.
``MEAN_SD`` and ``MEAN_SEM`` also draw a shaded spread band of one standard
deviation or standard error of the mean around the combined row.
``LOG2_RATIO`` adds ``Pseudocount`` to both values before taking the
logarithm and leaves cells missing when either shifted value is not
positive.

Hi-C tab
~~~~~~~~

.. list-table:: Hi-C tab fields
   :header-rows: 1
   :widths: 24 20 24 32

   * - Field
     - Default
     - Values
     - What it does
   * - ``Comparison``
     - ``INDIVIDUAL``
     - ``INDIVIDUAL``, ``SPLIT``, ``A_MINUS_B``, ``RATIO``, ``LOG2_RATIO``,
       ``MEAN``
     - Draw one Hi-C track, or compare matrices (see below).
   * - ``Palette``
     - ``VIRIDIS``
     - built-in palettes (custom palettes are not listed here)
     - Colour ramp for Hi-C cells.
   * - ``Clip percentile``
     - ``100``
     - > 0 and ≤ 100
     - Value below 100 sets the upper colour limit to that percentile of the
       non-zero absolute values, which increases contrast in the low end.
       Signed comparisons use a symmetric range.
   * - ``Normalization``
     - ``AS_STORED``
     - ``AS_STORED``, ``WINDOW_OE``, ``KR``, ``VC``, ``VC_SQRT``, ``SCALE``,
       ``COOLER_BALANCED``
     - Matrix normalisation; see below.
   * - ``Bin bp (0 auto)``
     - ``0``
     - 0–100000000
     - Bin size; ``0`` chooses a common resolution automatically.
   * - ``Pseudocount Hi-C``
     - ``1``
     - ≥ 0
     - Added before the logarithm in the ``LOG2_RATIO`` comparison.
   * - ``Matched inputs``
     - off
     - checkbox ``Inputs are comparable``
     - Confirms that the Hi-C inputs really are comparable; required for every
       comparison other than ``INDIVIDUAL``.

Hi-C comparison
~~~~~~~~~~~~~~~

* ``SPLIT`` draws A in the upper triangle and B in the lower triangle.
* ``A_MINUS_B``, ``RATIO`` and ``LOG2_RATIO`` compute the cell-by-cell
  difference, ratio or log2 ratio of A over B.
* ``MEAN`` computes, cell by cell, the arithmetic mean of two or more
  comparable matrices.  Each matrix is normalised first with the selected
  ``Normalization``.  A cell missing in any input stays missing and is drawn
  in grey.  Select at least two Hi-C tracks.
* ``Matched inputs`` records your confirmation that assembly version,
  resolution, processing method and sequencing depth are comparable.  The
  option cannot verify the provenance of the data files.
* ``INDIVIDUAL`` draws each selected Hi-C track in its own row.

The A/B pair follows the track order in the list.  ``A_MINUS_B``,
``RATIO``, ``LOG2_RATIO`` and ``SPLIT`` need exactly two Hi-C tracks; any
other count is rejected with an explanatory message.

Resolution and normalization
~~~~~~~~~~~~~~~~~~~~~~~~~~~~

* In automatic mode (``Bin bp (0 auto) = 0``) each matrix is read at a
  resolution chosen to give about 600 bins across the region.  When two or
  more Hi-C matrices are compared or share one figure, a resolution common to
  all of them is used.  If the figure has several regions and ``Shared
  ranges`` is on, the common resolution is chosen from the largest region
  span in the grid.
* A non-zero ``Bin bp (0 auto)`` must be a resolution shared by every
  compared matrix; the error message lists the common bin sizes when it is
  not.
* A comparison stops with a message when there is no common resolution, when
  required weights are unavailable, or when the bin edges differ between
  matrices.
* ``AS_STORED`` reads the values stored in the file.  ``KR``, ``VC``,
  ``VC_SQRT`` and ``SCALE`` need Juicer weights for the selected resolution.
  ``COOLER_BALANCED`` needs the Cooler ``bins/weight`` values.
  ``WINDOW_OE`` computes the expected value from pixels at the same distance
  in the current window, so changing the window changes the result.
* A single matrix may contain at most 1000 bins.  If a region resolves to
  more than 1000 bins, shrink the region or choose a larger bin size.
* ``Clip percentile`` adjusts the upper colour limit.  When comparing
  matrices, check the numeric range in each legend as well; missing values
  are kept separate from zero.

Genes & loops tab
~~~~~~~~~~~~~~~~~

.. list-table:: Genes & loops tab fields
   :header-rows: 1
   :widths: 24 16 22 38

   * - Field
     - Default
     - Range
     - What it does
   * - ``Longest per name``
     - off
     - on / off
     - Keeps only the longest model for each gene name.
   * - ``Only this gene``
     - empty
     - gene name
     - Shows only gene models whose name matches (case-insensitive).
   * - ``Highlight gene``
     - empty
     - gene name
     - Draws the matching gene in red (case-insensitive).
   * - ``Exon height``
     - ``8``
     - 1–80
     - Exon box height in pixels.
   * - ``Arrow spacing``
     - ``28``
     - 8–300
     - Distance between strand-direction arrows, in pixels.
   * - ``Loop min. score``
     - ``-1e30``
     - any number
     - Loops below this score are omitted.
   * - ``Loop min bp``
     - ``0``
     - 0–2147483647
     - Minimum distance between the midpoints of the two loop ends.
   * - ``Loop max bp (0 off)``
     - ``0``
     - 0–2147483647
     - Maximum distance between the midpoints; ``0`` means no upper limit.
   * - ``Weight loop lines``
     - off
     - on / off
     - Arc width follows the square root of the loop score relative to the
       largest positive score in the region (from 0.6 px up to about 4 px).
       Without it, all loops use the same stroke width.

Loop and gene options
~~~~~~~~~~~~~~~~~~~~~

* Loop distance limits apply to the distance between the midpoints of a
  loop's two ends.  ``Loop max bp (0 off) = 0`` disables the upper limit.  A
  loop is drawn only when both ends lie inside the panel region.
* ``Weight loop lines`` weights arcs by ``sqrt(score / max positive score in
  the region)``; the arc thickness ranges from 0.6 px to about 4 px.
* ``Orient by strand`` / negative-strand BED regions reverse gene models,
  exons and direction arrows together with the axes.
* Gene labels are placed in free vertical rows.  When space runs out, fewer
  labels are drawn and the panel shows a ``Dense region • N overlapping``
  warning; increase ``Row height (px)`` or use a smaller region to show more
  labels.
* Genes with unknown strand direction are drawn without direction arrows.
* To filter a circular links *layer* by score and distance, right-click the
  layer row and choose ``Filter links…``; see :doc:`circular_links`.

Preview, export, grid and batch
~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~

``Preview`` renders a thumbnail.  ``Export grid…`` writes the whole grid as a
single file; if the chosen name lacks the format extension it is appended,
and replacing an existing file asks for confirmation first.  A grid may
contain at most 60 regions.

``Batch…`` asks for a directory, creates a new ``figures-…`` subfolder in
it, and renders each region to a separate file in that subfolder.  It also
writes the settings (``figure.properties``) and a result list
(``export_report.tsv``); with PDF output the pages are also merged into
``combined.pdf``.  Per-region failures do not stop the remaining regions:
they are listed in the report and summarised in a dialog at the end.

``Save settings…`` and ``Load settings…`` store and reload the form plus the
selected track identities and paths.  Saved settings contain local paths,
regions and track names, so inspect them before sharing.  On load, numeric
values outside the allowed ranges are rejected, and tracks that are not
currently loaded are reported as ``Missing tracks:`` and left unselected.

Signals, gene models and Hi-C matrices drawn here use the same range and
normalisation semantics as the command-line renderer described below.  The
default ``BARS`` style, ``Signal colors``, ``Signal bins`` and the loop/gene
options are shared with the command line.

Track properties
----------------

``View → Track properties…`` opens the ``Track properties`` dialog.  The left
side lists every track; select one or more tracks.  Only the fields whose
check boxes are ticked are changed when you press ``Apply selected fields``:

.. list-table:: Track properties controls
   :header-rows: 1
   :widths: 24 22 54

   * - Control
     - Default
     - What it does
   * - ``Rename`` + name field
     - off
     - Renames the selected tracks.  ``{n}`` is replaced by the 1-based
       position of the track within the selection and ``{name}`` by its
       current name, for example ``Sample {n} • {name}``.  When more than one
       track is selected the pattern must contain ``{n}`` or ``{name}``.
   * - ``Color sequence``
     - ``SINGLE``
     - ``SINGLE``, ``OKABE_ITO``, ``PAIRED``, ``GRAYS``.  The named
       sequences cycle through their colours in selection order;
       ``SINGLE`` applies the one colour chosen with ``Pick color…`` or the
       hex field.
   * - ``Color`` + hex field
     - unchecked
     - Sets the colour (``#RRGGBB``); selecting a sequence ticks this box.
   * - ``Height`` + spinner
     - unchecked, 80
     - 1–5000 px.  Sets the track height.
   * - ``Range`` + ``Minimum`` / ``Maximum``
     - unchecked
     - Finite limits with ``Minimum < Maximum``.  For data tracks it sets the
       data range and turns auto-scale off; for Hi-C tracks it sets the
       colour limits.
   * - ``Automatic``
     - follows the track
     - With ``Range``, restores automatic scaling (data auto-scale on, Hi-C
       colour limits automatic).
   * - ``Hi-C palette`` + ramp
     - unchecked
     - Hi-C tracks only.  Changes the colour palette; the custom palette is
       not offered in this dialog.
   * - ``Copy style``
     - —
     - Fills the form from the highlighted track: height and colour, range
       for data/Hi-C tracks, palette for Hi-C tracks.
   * - ``Apply selected fields``
     - —
     - Applies the ticked fields to the current selection.
   * - ``Undo`` / ``Redo``
     - —
     - Steps back and forth through the property changes made since this
       dialog was opened (up to 50 steps).
       If tracks have been added or removed in the meantime, a message asks
       you to reopen the dialog.

Undo and redo are local to the open Track properties window; closing and
reopening the dialog starts a fresh history.  Renaming, colouring, height
and range changes apply immediately to the tracks shown in the main window.

Sashimi junction width and count labels
---------------------------------------

The Sashimi plot's right-click menu now has ``Junction width and count
labels…``.  It opens the ``Sashimi style • all plots`` dialog:

.. list-table:: Sashimi style dialog
   :header-rows: 1
   :widths: 24 16 22 38

   * - Field
     - Default
     - Range
     - What it does
   * - ``Maximum arc width``
     - ``3.0``
     - 0.25–24.0, step 0.25
     - Maximum width of a junction arc.  Thinner junctions scale down from
       this value.
   * - ``Count label size``
     - ``11``
     - 6–72
     - Font size of the junction count labels.
   * - ``Label counts at or above``
     - ``0``
     - 0–2147483647
     - Draws count text only on junctions whose depth is at least this
       value.  The arcs themselves are not filtered (``0`` labels every
       junction).

The values apply to the Sashimi plots in the current process; they are not
saved as preferences.  See :doc:`sashimi` for the other Sashimi additions.

Autosave and crash recovery
---------------------------

Open the settings from ``File → Autosaved Sessions → Autosave settings…``
or, inside the Circular View, from ``Project ▾ → Autosaved Sessions → Autosave
settings…``.

.. list-table:: ``Autosave settings`` dialog
   :header-rows: 1
   :widths: 40 30 30

   * - Field
     - Default
     - Meaning
   * - ``Minutes between backups``
     - ``10``
     - Minimum 1.  Minutes between timed backup checks when timed backups are
       enabled.
   * - ``Timed backups to keep (0 disables the timer)``
     - ``0``
     - A positive number keeps that many timed backups; ``0`` turns timed
       backups off.
   * - ``Save on exit``
     - on
     - Writes the exit checkpoint when the application closes normally.
   * - ``Open the most recent complete backup on startup``
     - off
     - Automatically opens the newest backup that parses completely at the
       next start.

The dialog accepts whole numbers in the allowed ranges, confirms with ``OK``
or ``Cancel``, and says that a session XML includes file paths and imported
circular data.
Changed settings take effect immediately after ``OK``: a positive retention
count and interval (re)start the timer, and a retention count of 0 stops it.
Defaults are used only when no earlier preference exists.

* **For crash recovery**, set for example ``Minutes between backups`` to 5
  and ``Timed backups to keep`` to 5.  After a crash you can recover at most
  the state of the last successful backup.
* After a restart, choose a backup from the ``Autosaved Sessions`` submenu
  (also available under ``Project ▾ → Autosaved Sessions`` in the Circular
  View), or tick ``Open the most recent complete backup on startup`` before
  crashing.  The menu lists the exit checkpoint and the timed backups, and
  shows ``No recovery files yet`` when there is nothing to restore.
* Startup recovery scans for the most recent backup that is complete and
  skips truncated or unparseable XML files.
* If the launch arguments specify a session, data files, a genome, a region
  or a batch script, that explicit request takes priority over startup
  recovery.
* External file availability is checked again when a backup is opened, so
  moved local files may still need to be relinked.
* Older timed backups are deleted after the next successful save.  Backups
  live in the application data directory; before switching to a different
  portable directory, save a complete session so it is not left behind.

Search, name candidates and local files
---------------------------------------

* **Same-name genes.**  The selected annotation index (GTF / GFF / GFF3 /
  GVF) keeps genes that share a name at different loci instead of collapsing
  them into one.
* **Candidate picker.**  When a search against the selected annotation index
  returns more than one hit and either two hits share the same gene name or
  there are more than 50 hits, the ``Gene matches`` dialog lists them as
  ``name · identifier · locus strand``.  Select up to 50 loci and press
  ``OK`` (or ``Cancel``); selecting none or more than 50 reports
  ``Select between 1 and 50 loci.``  A list of distinct gene names of 50 or
  fewer goes straight to the gene-list panels without this dialog.
* **Mixed queries and a shared start rule.**  The search box accepts genes,
  intervals and separators in one query.  Circular View intervals use the
  same start rule as linear search: interval text is 1-based and closed, so
  ``chr1:1-100`` and a BED row ``chr1 0 100`` describe the same region.
* **Derived cache.**  Automatic decompression, annotation sorting and FASTA
  line-length normalisation write into a separate ``derived`` cache inside
  the application data directory.  The cache key is the canonical source
  path plus the file size and modification time.  Override its location with
  the JVM property ``-Dmyigv.cache=<directory>``.  Make sure the cache disk
  has room for decompressed copies and indexes.
* **Indexes beside sources.**  A missing index can still be created next to
  the source file.  A stale or unreadable GTF/GFF index is left in place, and
  a separate copy is built in the cache instead.
* **Offline pack.**  The bundled offline pack contains 123 resource records.
  Reference sequence and remote tracks that are not part of the pack still
  require a reachable data source.

See :doc:`gene_search`, :doc:`auto_indexing` and :doc:`offline_resources` for the
complete descriptions of those features.

Performance settings
--------------------

``View → Performance…`` opens the ``Performance • restart to apply`` dialog.
Settings are stored per installation in ``performance.properties`` and are
read at startup, so save and restart the application to apply them.

.. list-table:: Performance dialog
   :header-rows: 1
   :widths: 30 12 16 42

   * - Field
     - Default
     - Range
     - What it controls
   * - ``Java memory used / limit``
     - —
     - read-only
     - Current heap use and maximum heap of the running process.
   * - ``Hi-C cache per file (MB)``
     - ``256``
     - 32–2048
     - In-memory cache for each open Hi-C file.
   * - ``SFTP cache per stream (MB)``
     - ``32``
     - 2–256
     - Read cache for each SFTP stream.
   * - ``SFTP blocks ahead``
     - ``2``
     - 0–8
     - How many blocks ahead SFTP reads prefetch.  Stale requests are
       discarded and short reads are retried on the current connection.
   * - ``Signal windows``
     - ``2048``
     - 64–8192
     - Number of signal windows kept cached.
   * - ``Read workers``
     - ``2``
     - 1–8
     - Parallel reader threads.
   * - ``Circular signal quality``
     - ``Balanced``
     - ``Fast``, ``Balanced``, ``Publication``
     - Sampling quality of signals drawn in the Circular View.

``Save`` writes the values, ``Reset to defaults`` writes the defaults, and
``Cancel`` leaves the file untouched.  Directory favourites and recent
locations are kept only for the current process; they are not carried over
to the next launch.

Windows batch export and the command line
-----------------------------------------

The same figure model and renderer can be run headless from a Windows batch
file.  In a built source tree run it from the project root as shown below;
the examples assume the local data files sit one directory above the project
root.  Inside the generic ZIP the command is ``.\figure-batch.bat`` at the
top level, and the chromosome length tables are in ``lib\genomes``.  The
output directory must not exist yet, and its parent directory must already
exist.

.. code-block:: powershell

   .\scripts\figure-batch.bat genomes\sizes\hg38.chrom.sizes examples\figure-batch.properties signal-out ..\Scr_R1_IP.bw ..\Scr_R1_input.bw
   .\scripts\figure-batch.bat genomes\sizes\hg38.chrom.sizes examples\figure-comparison.properties hic-out ..\GSE280419_HiC_AID_0h.hic ..\GSE280419_HiC_AID_48h.hic

Arguments, in order:

#. a chromosome length table (for example ``hg38.chrom.sizes``);
#. a UTF-8 ``.properties`` settings file;
#. the new output directory;
#. zero or more track files, passed in the order the figure should use
   (the first signal track is A, the second is B).  If no track files are
   given, the ``source.N`` paths recorded in the settings file are used.

The batch launcher runs Java headless with a 4 GB maximum heap and keeps its
own settings in a ``myigv_data`` directory inside the distribution.
``--help`` prints the arguments and ``--version`` prints the application
version.

Settings files
~~~~~~~~~~~~~~

.. list-table:: Commonly used settings
   :header-rows: 1
   :widths: 34 20 46

   * - Property
     - Default
     - Meaning
   * - ``regions``
     - empty
     - Genes or intervals, with multiple entries separated by the literal
       two characters ``\n``.  Interval text is 1-based closed; BED rows (chr,
       start, end, optional title, score, optional strand) are 0-based
       half-open.  ``Grid=true`` accepts 1–60 regions.
   * - ``Grid``
     - ``false``
     - ``false`` exports one file per region; ``true`` exports one combined
       figure ``grid.<ext>``.
   * - ``Title``, ``Columns``, ``Spacing (px)``, ``Font``, ``Font size``,
       ``Row height (px)``, ``Width``, ``Height (0 auto)``, ``Units``,
       ``DPI``, ``Format``
     - empty, 2, 24, ``SansSerif``, 17, 110, 1600, 0, ``px``, 300, ``PNG``
     - Layout and output; same meaning as in the Figure Designer ``Layout``
       tab (``Columns`` applies to grids).  ``Format`` is ``PNG``,
       ``PNG_ALPHA``, ``TIFF``, ``SVG`` or ``PDF``.
   * - ``Style``
     - ``BARS``
     - ``LINE``, ``AREA``, ``BARS``, ``STEP``, ``HEATMAP``, ``OVERLAY``,
       ``MIRROR``.
   * - ``Signal bins``, ``Signal colors``
     - 800, ``SINGLE``
     - As in the ``Signals`` tab.
   * - ``Comparison``, ``Matched inputs``
     - ``INDIVIDUAL``, ``false``
     - Comparison mode (``SPLIT``, ``A_MINUS_B``, ``RATIO``,
       ``LOG2_RATIO``, ``MEAN``) and the comparability confirmation.  A
       comparison other than ``INDIVIDUAL`` requires ``Matched inputs=true``.
   * - ``Clip percentile``, ``Normalization``, ``Bin bp (0 auto)``,
       ``Palette``
     - 100, ``AS_STORED``, 0, ``VIRIDIS``
     - As in the ``Hi-C`` tab.
   * - ``Shared ranges``, ``Panel letters``, ``Genomic axis``, ``Align``,
       ``Orient by strand``, ``Flank (bp)``
     - ``true``, ``false``, ``false``, ``REGION``, ``false``, 0
     - As in the ``Layout`` tab.
   * - ``Loop min. score``, ``Loop min bp``, ``Loop max bp (0 off)``,
       ``Weight loop lines``, ``Longest per name``, ``Only this gene``,
       ``Highlight gene``, ``Exon height``, ``Arrow spacing``
     - ``-1e30``, 0, 0, ``false``, ``false``, empty, empty, 8, 28
     - As in the ``Genes & loops`` tab.

As usual in a Java ``.properties`` file, spaces inside a key are escaped
with a backslash, for example ``Panel\ letters=true`` or ``Shared\
ranges=true``.  Ready-made examples are shipped in ``examples/``:
``figure-batch.properties`` (signal panels), ``figure-comparison.properties``
(two Hi-C sources), ``figure-grid.properties`` (one combined grid) and
``figure-mean.properties`` (multi-replicate Hi-C ``MEAN``).  The values in
those examples are demonstrations; adjust them to your data.

Outputs and exit status
~~~~~~~~~~~~~~~~~~~~~~~

* With the default ``Grid=false``, each region is written as
  ``0001_<label>.<ext>``, ``0002_<label>.<ext>`` … in the output directory.
  For PDF output, the pages are also merged into ``combined.pdf``.
* With ``Grid=true``, the combined figure is written as ``grid.<ext>``.
* Both modes write the effective settings to ``figure.properties`` in the
  output directory.  That file records input file paths, so inspect it
  before sharing.
* Both modes write ``export_report.tsv`` with the columns ``region``,
  ``locus`` and ``result``.  Unresolved inputs are listed as ``Unresolved``;
  a failed region records its error text in ``result``.
* Check ``export_report.tsv`` and the process exit code.  If some regions
  fail, the files already exported are kept and the process exits non-zero.
  A non-zero exit also means the start-up arguments or settings were
  rejected (for example a missing input file, an existing output directory,
  a malformed number, or a comparison without ``Matched inputs=true``).

Grid output and replay
~~~~~~~~~~~~~~~~~~~~~~

.. code-block:: powershell

   .\scripts\figure-batch.bat genomes\sizes\hg38.chrom.sizes examples\figure-grid.properties grid-out ..\Scr_R1_IP.bw ..\Scr_R1_input.bw ..\hg38_genes.bed
   .\scripts\figure-batch.bat genomes\sizes\hg38.chrom.sizes grid-out\figure.properties replay-out

Setting ``Grid=true`` makes the command write one multi-panel figure instead
of one file per region.  The second command replays the settings saved by a
previous run; explicit track files may be appended after the output
directory, in which case the files are read in the new input order.  In a
Windows portable directory use ``.\figure-batch.bat``.

The generic ZIP and Windows ZIP are accompanied by their SHA-256 checksum
files in the same directory.

Caching and export reliability
------------------------------

* **Linear Hi-C images** are cached together with the colour scale used when
  they were drawn.  Dragging a panel invalidates its old requests.  The image
  cache is bounded by pixel footprint and entry count; a single very large
  image can exceed the cache budget on its own.
* **Circular View tiles.**  The ring skips queued subdivision windows that
  have already scrolled out of view.  Reloading a data source clears the
  colour-scale sample cache.  When the number of visible windows exceeds the
  cache setting, visible windows are kept in preference to others.
* **Circular export readiness.**  Before exporting, the Circular View checks
  the data for the current window.  If loading is still in progress, the
  ``Preparing figure`` dialog shows ``Loading data…`` (with ``Cancel
  export``) and lets you wait or cancel.  If regions are missing or failed,
  the ``Check figure data`` dialog lists the track names and regions and
  offers ``Cancel``, ``Export current view`` or ``Export with all eligible
  links``; choosing to continue may produce a figure with missing data.  If
  a new read error occurs while the figure is being drawn, an existing
  target file is kept unchanged.
* **Compressed annotations.**  Loading a local compressed annotation checks
  the BGZF and Tabix index.  A stale, blank or unparseable index triggers a
  separate decompression and rebuild; the original file and its index are
  kept.  The cache identifies versions by file path, size and modification
  time, so a content replacement that keeps both size and modification time
  cannot be recognised.

The Circular View ``Export ▾`` menu and the Figure Designer ``Format`` list
share five output formats: ``PNG image``, ``PNG transparent``, ``TIFF
image``, ``SVG vector`` and ``PDF vector`` (the Circular View menu items read
``Export PNG…``, ``Export PNG_ALPHA…``, ``Export TIFF…``, ``Export SVG…``
and ``Export PDF…``).

Related chapters
----------------

* :doc:`gene_search`, :doc:`auto_indexing`, :doc:`offline_resources`
* :doc:`hic`, :doc:`circular_hic`, :doc:`circular_data_tracks`,
  :doc:`circular_links`
* :doc:`circular_view_options`, :doc:`circular_export`
* :doc:`sashimi`, :doc:`view_interactions`
* :doc:`whats_new` — additions up to 1.0.3
