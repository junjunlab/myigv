=================================
Zoom, axes and panel scaling
=================================

This page groups three interface refinements that ``myIGV`` adds over upstream
IGV 2.19.8: Ctrl + wheel zoom with zoom-to-cursor, a configurable Y-axis range
label, and per-panel Group Autoscale for gene facets.

Ctrl + wheel zoom (fix and zoom-to-cursor)
------------------------------------------

In addition to the coordinate-bar ``+/-`` buttons, the zoom slider and the
right-click menu, ``myIGV`` supports **Ctrl + mouse wheel** (⌘ / Meta on macOS)
to zoom the current view.

IGV 2.19.8 actually shipped a version of this logic, but two bugs made it feel
broken:

#. It computed ``zoomIncr = -wheelRotation / 2``. With Java integer division, a
   single wheel notch (``wheelRotation = ±1``) yields ``0`` — no zoom at all. You
   had to scroll two notches to get one step, so the feature felt unresponsive.
#. Zoom was centred on the **view centre** rather than the pointer, so the locus
   under the cursor drifted away as you zoomed.

``myIGV`` fixes both:

* one notch now equals one zoom step (scroll up = zoom in, scroll down = zoom
  out);
* **zoom-to-cursor**: the zoom is anchored at the genome coordinate under the
  pointer, so that locus stays put — the experience is close to a map or a web
  browser.

The changes are confined to ``DataPanel.mouseWheelMoved``:

* ``zoomIncr = -wheelRotation`` (the ``/2`` is removed);
* a new ``ReferenceFrame.doIncrementZoomAtCursor(zoomIncr, cursorGenomePos,
  cursorPixelX)`` first calls ``setZoom`` to change the level and recompute the
  scale, then resets the origin via ``origin' = cursorGenomePos − newScale ×
  cursorPixelX`` so the locus beneath the pointer remains at the same X pixel
  after zooming (rather than being moved to the screen centre);
* ``e.consume()`` prevents the event from also triggering vertical scrolling.

.. figure:: images/zoom_tip.png
   :alt: Circular ring sector with chr9 and chr8 ideogram bands and two red interaction arcs before a wheel notch
   :width: 100%

   Zoomed detail of the whole-genome ring before a single wheel notch toward the
   cursor: the curved hg38 ideogram across the chr9 | chr8 boundary (chr9 on the
   left, chr8 on the right, real cytoband stripes, Mb tick labels and chromosome
   names) with two red interaction arcs drawn from real ``hg38_links.bed`` rows.

.. figure:: images/zoom_tip_after.png
   :alt: The same chr9 and chr8 ring sector after one wheel notch toward the cursor
   :width: 100%

   The same sector after one wheel notch toward the cursor on chr9.  The two
   captures differ in only a small fraction of pixels (about 3.5 %) — the
   difference is deliberately subtle: the chr9 band, its ticks and the arc
   anchors rescale around the pointer, which itself stays put, rather than the
   arcs and ideogram visibly scaling up.

.. note::

   These two captures come from the headless render harness and show a
   **circular ring sector**, not a tooltip or a horizontal track panel.  They
   are a before/after pair for a single zoom step toward the cursor, not a
   dramatic magnification: on the ring one Shift + wheel notch narrows the
   chromosome window under the pointer (the ring counterpart of the
   ``doIncrementZoomAtCursor`` call used by the linear ``DataPanel`` and by the
   Sashimi plot).

.. note::

   Ctrl + wheel zooms **only the panel under the pointer** — a single view, or
   one row within a multi-gene facet. Without Ctrl/Meta, the wheel keeps the
   original behaviour of scrolling the track list vertically.

Y-Axis Range Label (right-click submenu)
-----------------------------------------

Data tracks such as bigwig and line plots show a ``[min - max]`` Y-axis range
label in their upper-left corner. You can now configure it from
**right-click → Y-Axis Range Label** on a track.

.. list-table:: Y-Axis Range Label parameters
   :header-rows: 1
   :widths: 26 30 16 28

   * - Option
     - Values
     - Default
     - What it does
   * - ``Font size``
     - 8 / 9 / 10 / 11 / 12 / 14 / 16 / 18 / 20
     - ``8``
     - Font size of the ``[min - max]`` label. Single-select.
   * - ``Position``
     - ``Top left`` / ``Top right``
     - ``Top left``
     - Corner in which the label is drawn. Single-select.

Choices take effect **immediately** (no restart) and are remembered in the
global preferences. The setting is **global** — it affects the range labels of
all data tracks.

.. figure:: images/group_scale_axis_zoom.png
   :alt: Genome selector and grouped data tracks with a red zoom annotation
   :width: 100%

   A grouped data-track panel showing the ``Human (GRCh38/hg38)`` genome
   selector, black/white band tracks and a thick red line with a red box
   marking the zoomed region.  This capture contains no ``[min - max]`` range
   labels; the configurable ``[min - max]`` labels themselves are visible in
   ``group_scale_axis_zoom2.png`` in the Group Autoscale section below.

.. note::

   If ``CHART_DRAW_Y_AXIS`` (the full left-hand axis with tick marks) is
   enabled, a different drawing path is used and this corner label is not
   shown; the settings above apply only to the default ``[min - max]`` corner
   label.

Implementation: ``Constants`` adds ``AXIS_RANGE_FONT_SIZE`` and
``AXIS_RANGE_POSITION`` (with two entries in ``preferences.tab``, defaults ``8``
/ ``left``); ``DataRenderer.drawScale`` uses ``FontManager.getFont(size)`` and
``FontMetrics`` to compute the baseline (so a larger font is not clipped at the
top), and right-aligns with ``arect.x + arect.width - textWidth - 5`` for
``right`` or left-aligns with ``arect.x + 5`` otherwise;
``TrackMenuUtils.getAxisRangeLabelItem()`` adds the ``Y-Axis Range Label``
submenu below ``Show Data Range`` and calls ``IGV.repaint()`` on change.

Group Autoscale per gene panel
------------------------------

When several bigwig tracks share **Group Autoscale** in a multi-gene facet
(gene list), upstream IGV 2.19.8 computes a single data range from **all
facets combined**. A high-signal gene then pulls the overall Y axis up and
flattens the signal in low-signal genes (for example an input group), hiding
real differences.

``myIGV`` changes the default so Group Autoscale computes **each facet
separately**: all group members inside one facet share a range, but different
facets do not influence each other. In the example above the JUN panel might
show ``[0 - 30]`` while the JUND panel shows ``[0 - 169]``, and the input
group's peaks become visible again.

.. list-table:: Group Autoscale parameters
   :header-rows: 1
   :widths: 34 16 16 34

   * - Option
     - Values
     - Default
     - What it does
   * - ``Group scale each gene panel``
     - on / off
     - on
     - Checkbox located directly below ``Group Autoscale`` in the track
       right-click menu (and in the Circular View's ``Y-axis scale
       (multi-sample)`` popup). When on, each gene facet computes its own
       shared range; unchecking restores the upstream global behaviour (one
       range for the whole view). The choice is remembered.

.. note::

   Some older notes and README text call this option ``Autoscale each gene
   panel separately``.  The current label in the source is ``Group scale each
   gene panel`` (``TrackMenuUtils.java`` and ``IGVContentPane.java``).  It is
   the same setting.

.. figure:: images/circular_group_pergene.png
   :alt: Per-gene group autoscale in the circular view
   :width: 100%

   Per-gene group autoscale in the circular view, where each facet uses its own
   data range. With the option unchecked, all facets fall back to one global
   range (upstream IGV 2.19.8 behaviour).

.. figure:: images/circular_group_global.png
   :alt: Global group autoscale in the circular view
   :width: 100%

   The same data with the per-gene option off: one global range is shared by
   every facet, so low-signal panels are flattened by the high-signal ones.

.. figure:: images/group_scale_axis_zoom2.png
   :alt: Numeric track with its own Y-axis range label under per-panel scaling
   :width: 100%

   The ``[min - max]`` range label is computed per panel, which is what makes
   the difference visible when several facets are shown side by side.

Implementation: ``Track`` gains ``getDataRange(ReferenceFrame)`` (defaulting to
the global range); ``AbstractTrack`` stores a "panel name → DataRange" map and
``setDataRange(DataRange)`` clears the per-facet values; ``Autoscaler`` computes
per ``ReferenceFrame`` when in gene-list mode with the option on; and
``XYPlotRenderer`` / ``LineplotRenderer`` pick the range for the current facet
(including the left-side ``[min - max]`` axis label).
