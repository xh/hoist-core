### 🎁 New Features

* Added multi-sheet Excel workbooks to grid export. `xh/export` accepts a `sheets` list in place of
  top-level `meta` and `rows`, and renders one sheet per grid. Sheets get Excel-safe unique names,
  unique table names, and an optional `tabColor`. Sheets stay formatted in order while their
  combined cell count fits within `streamingCellThreshold`, and the rest are streamed. Single-grid
  exports are unchanged.
* Added `GridExportImplService.renderWorkbook()`, which returns a workbook's bytes for server-side
  callers such as a job that emails a report. Its Groovydoc documents the sheet payload.
