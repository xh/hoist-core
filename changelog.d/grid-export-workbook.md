### 🎁 New Features

* Added multi-sheet Excel workbooks to grid export. `xh/export` accepts a `sheets` list in place of
  top-level `meta` and `rows`, and renders one sheet per grid. Sheets get Excel-safe unique names,
  unique table names, and one tab colour per `report`. In a workbook with more than one report,
  each sheet name starts with its report. Only a sheet over `streamingCellThreshold` loses its
  formatting. Single-grid exports are unchanged. See xh/hoist-react#5170.
* Added `GridExportImplService.renderWorkbook()`, which returns a workbook's bytes for server-side
  callers such as a job that emails a report. Its Groovydoc documents the sheet payload.
