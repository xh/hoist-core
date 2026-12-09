/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.export

import io.xh.hoist.BaseService
import io.xh.hoist.exception.RoutineRuntimeException
import org.apache.poi.ss.usermodel.Row
import org.apache.poi.ss.usermodel.Cell
import org.apache.poi.ss.usermodel.Sheet
import org.apache.poi.ss.usermodel.FillPatternType
import org.apache.poi.ss.usermodel.VerticalAlignment
import org.apache.poi.ss.util.AreaReference
import org.apache.poi.ss.util.CellReference
import org.apache.poi.ss.util.WorkbookUtil
import org.apache.poi.ss.SpreadsheetVersion
import org.apache.poi.xssf.usermodel.DefaultIndexedColorMap
import org.apache.poi.xssf.usermodel.XSSFCellStyle
import org.apache.poi.xssf.usermodel.XSSFColor
import org.apache.poi.xssf.usermodel.XSSFTable
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.apache.poi.xssf.streaming.SXSSFWorkbook
import org.openxmlformats.schemas.spreadsheetml.x2006.main.*

import java.awt.Color
import java.awt.GraphicsEnvironment
import java.time.LocalDate

/**
 * Service to export row data to Excel or CSV.
 *
 * Uses the following properties from `xhExportConfig`:
 *
 *      `streamingCellThreshold`:   Maximum cell count to export to Excel as fully formatted tables. Cells beyond it
 *                                  use Apache POI's streaming API, which frees up heap space but drops the table,
 *                                  outline and column sizing. In a workbook, sheets stay formatted in order while
 *                                  their combined cell count fits, and each sheet that does not fit is streamed.
 *                                  See https://poi.apache.org/components/spreadsheet/how-to.html#sxssf
 */
class GridExportImplService extends BaseService {

    def configService

    private Date lastExportDate = null
    private Long exportCount = 0

    void init() {
        if (instanceLog.debugEnabled) {
            GraphicsEnvironment ge = GraphicsEnvironment.localGraphicsEnvironment
            logDebug(
                'Fonts available for Excel Column Sizing',
                ge.allFonts*.name.toString()
            )
        }
    }

    /**
     * Return map suitable for rendering file with grails controller render() method.
     *
     * Accepts one grid's export as top-level `type`, `meta` and `rows`, or a multi-sheet Excel
     * workbook as `sheets` - see {@link #renderWorkbook}.
     */
    Map getBytesForRender(Map params) {
        List<Map> sheets = params.sheets as List<Map>
        if (sheets != null) {
            return withDebug([
                _msg: 'Generating Workbook Export',
                _filename: params.filename,
                sheets: sheets.size(),
                rows: sheets.sum(0) { (it?.rows as List)?.size() ?: 0 }
            ]) {
                byte[] file = renderWorkbook(sheets)
                if (file == null) throw new RoutineRuntimeException('No data found to export.')
                return [
                    file       : file,
                    contentType: getContentType('excel'),
                    fileName   : getFileName(params.filename as String, 'excel')
                ]
            }
        }

        withDebug([
            _msg: 'Generating Export',
            _filename: params.filename,
            rows: params.rows.size(),
            cols: params.meta.size()
        ]) {
            def ret =  [
                    file       : getFileData(params.type, params.rows, params.meta),
                    contentType: getContentType(params.type),
                    fileName   : getFileName(params.filename, params.type)
            ]

            noteExport()
            return ret
        }
    }

    /**
     * Render sheets to the bytes of one Excel workbook, one sheet per entry, in the order given.
     *
     * Each sheet is rendered exactly as a single-grid Excel export of the same data. Server-side
     * callers, such as a job that emails a report, can use this with no HTTP request involved.
     *
     * Each sheet is a map in the format that hoist-react's `GridExportService.getExportSheet()`
     * builds, and that its `ExportSheet` type documents:
     *
     *      `name`:     Sheet name. Made safe for Excel (at most 31 characters, none of `[]:*?/\`)
     *                  and unique within the workbook, ignoring case, with a ` (2)` style suffix. A
     *                  blank name becomes `Sheet N`, from its position in the workbook.
     *      `type`:     `excel` or `excelTable`. Any other type, such as `csv`, is rejected.
     *      `report`:   Optional label for the report the sheet belongs to. Sheets of one report
     *                  share a tab colour, and each report gets a different one, in order of first
     *                  appearance. Sheets with no report keep the default tab colour. If the
     *                  workbook holds more than one report, each sheet of a report is named
     *                  `Report - Name`. A long report is shortened first, so the name stays whole
     *                  where it can.
     *      `meta`:     One map per column: `field`, `type` (a hoist-react `FieldType`), `format`
     *                  (an Excel number format) and `width` (in Excel units, or null to size the
     *                  column to fit).
     *      `rows`:     Maps of `data`, one value per column, and `depth`. The first row holds the
     *                  column headers at depth 0. Summary rows follow at depth 0, then records at
     *                  their tree depth plus one, which sets their outline level. Values are
     *                  strings, with dates as `yyyy-MM-dd HH:mm:ss`. A value may instead be a map of
     *                  `value` with its own `format` and `type`.
     *
     * Null entries and sheets with no data rows are skipped. Sheets are formatted in order while
     * their combined cell count fits within `xhExportConfig.streamingCellThreshold`. Each sheet that
     * does not fit is written with POI's streaming API, which keeps its number formats and group
     * fills but drops its table, outline and column sizing.
     *
     * @param sheets the sheets to render
     * @return the workbook's bytes, or null if no sheet has data rows.
     */
    byte[] renderWorkbook(List<Map> sheets) {
        sheets = sheets?.findAll() ?: []
        def badType = sheets.find { !(it.type in ['excel', 'excelTable']) }
        if (badType) throw new RoutineRuntimeException("Workbook sheet type not supported: ${badType.type}")

        sheets = sheets.findAll { it.meta && (it.rows as List)?.size() > 1 }
        if (!sheets) return null

        def names = uniqueSheetNames(sheets),
            tabColors = tabColorsByReport(sheets)

        def ret = renderExcelWorkbook(
            sheets.withIndex().collect { Map sheet, int i ->
                sheet + [
                    name     : names[i],
                    tableName: "ExportTable${i + 1}".toString(),
                    tableId  : i + 1,
                    tabColor : tabColors[reportOf(sheet)]
                ]
            }
        )
        noteExport()
        return ret
    }


    //------------------------
    // Implementation
    //------------------------
    // FieldType from Field.js in Hoist-React
    private final static def FieldType = [AUTO: 'auto', BOOL: 'bool', DATE: 'date', INT: 'int', LOCAL_DATE: 'localDate', NUMBER: 'number', STRING: 'string'].asImmutable()
    // ExcelFormat from ExcelFormat.js in Hoist-React
    private final static def ExcelFormat = [LONG_TEXT: 'Text'].asImmutable()
    private final static int MAX_SHEET_NAME_LENGTH = 31
    private final static int MIN_REPORT_PREFIX_LENGTH = 8
    private final static String REPORT_SEPARATOR = ' - '
    // Tab colours for workbook sheets, one per report. Reports past the last colour reuse them.
    private final static List<Color> TAB_COLORS = [
        new Color(68, 114, 196),    // blue
        new Color(237, 125, 49),    // orange
        new Color(112, 173, 71),    // green
        new Color(255, 192, 0),     // gold
        new Color(112, 48, 160),    // purple
        new Color(91, 155, 213),    // light blue
        new Color(165, 165, 165),   // grey
        new Color(158, 72, 14)      // brown
    ].asImmutable()

    private byte[] getFileData(String type, List rows, List meta) {
        switch(type) {
            case ['excel', 'excelTable']:
                return renderExcelWorkbook([
                    [name: 'Export', type: type, meta: meta, rows: rows, tableName: 'ExportTable', tableId: 1L]
                ])
            case 'csv':
                return renderCSVFile(rows)
            default:
                throw new RuntimeException('Export type not supported: ' + type)
        }
    }

    private String getContentType(String type) {
        switch(type) {
            case ['excel', 'excelTable']:
                return 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
            case 'csv':
                return 'text/csv'
            default:
                throw new RuntimeException('Export type not supported: ' + type)
        }
    }

    private String getFileName(String filename, String type) {
        def extension
        switch(type) {
            case ['excel', 'excelTable']:
                extension = '.xlsx'
                break
            case 'csv':
                extension = '.csv'
                break
            default:
                throw new RuntimeException('Export type not supported: ' + type)
        }
        return filename.endsWith(extension) ? filename : "${filename}${extension}"
    }

    // Render sheets, each a map of `name`, `type`, `meta`, `rows`, `tableName`, `tableId` and
    // `tabColor`, to one workbook. Sheets stay formatted in order while their combined cell count
    // fits within the streaming threshold, so formatted cells in memory never exceed it. Sheets that
    // do not fit are written last, through an SXSSFWorkbook that wraps the finished formatted sheets,
    // then all sheets are put back in order.
    private byte[] renderExcelWorkbook(List<Map> sheets) {
        // Nullable, as before: a null threshold compares below any count, so every sheet streams.
        Long threshold = config.streamingCellThreshold
        long formattedCells = 0
        def (streamed, formatted) = sheets.split { Map it ->
            long cells = (it.rows as List).size() * (it.rows[0].data as List).size()
            if (formattedCells + cells > threshold) return true
            formattedCells += cells
            return false
        }

        XSSFWorkbook xssfWb = new XSSFWorkbook()
        formatted.each { Map it -> renderSheet(xssfWb, xssfWb.createSheet(it.name as String), it, false) }

        def wb = streamed ? new SXSSFWorkbook(xssfWb, 100) : xssfWb
        streamed.each { Map it -> renderSheet(wb, wb.createSheet(it.name as String), it, true) }

        sheets.eachWithIndex { Map it, int i ->
            wb.setSheetOrder(it.name as String, i)
            if (it.tabColor) {
                xssfWb.getSheet(it.name as String).setTabColor(new XSSFColor(it.tabColor as Color, new DefaultIndexedColorMap()))
            }
        }
        // Formatted sheets were created first, so one of them may be active after the reorder.
        if (streamed && formatted) {
            wb.setActiveSheet(0)
            wb.setSelectedTab(0)
        }

        // Get byte array
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream()
        try {
            wb.write(outputStream)
        } finally {
            wb.close()
            if (streamed) wb.dispose()
        }
        outputStream.close()
        return outputStream.toByteArray()
    }

    private void renderSheet(wb, Sheet sheet, Map spec, boolean useStreamingAPI) {
        List rows = spec.rows as List,
            meta = spec.meta as List
        def tableRows = rows.size()
        def tableColumns = rows[0]['data'].size()
        def asTable = spec.type == 'excelTable' && !useStreamingAPI
        def maxDepth = rows.collect{it.depth}.max()
        def grouped = maxDepth > 0

        if (asTable) {
            // Create table
            XSSFTable xssfTable = sheet.createTable()
            AreaReference tableRange = new AreaReference(new CellReference(0, 0), new CellReference(Math.max(1, tableRows - 1), tableColumns - 1), SpreadsheetVersion.EXCEL2007)
            CTTable table = xssfTable.getCTTable()
            table.setRef(tableRange.formatAsString())
            table.setDisplayName(spec.tableName as String)
            table.setName(spec.tableName as String)
            table.setId(spec.tableId as Long)

            // Style table
            CTTableStyleInfo tableStyle = table.addNewTableStyleInfo()
            tableStyle.setName('TableStyleMedium2')
            tableStyle.setShowColumnStripes(false)
            tableStyle.setShowRowStripes(!grouped)

            // Create sortable header columns
            CTTableColumns columns = table.addNewTableColumns()
            CTAutoFilter autofilter = table.addNewAutoFilter()
            columns.setCount(tableColumns as Long)

            // First row's cells are column headers
            rows[0]['data'].eachWithIndex { name, index ->
                def colId = index + 1

                CTTableColumn column = columns.addNewTableColumn()
                column.setName(name.toString())
                column.setId(colId)

                CTFilterColumn filter = autofilter.addNewFilterColumn()
                filter.setColId(colId)
                filter.setShowButton(true)
            }
        }

        def definedWidthColumns = []
        meta.eachWithIndex{col, i -> if (col.width) {
            definedWidthColumns.add(i)
        }}

        def styles = [:],
            groupColors = [],
            pendingGroups = [],
            completedGroups = [],
            valueParseFailures = 0

        if (grouped) {
            def startColor = new Color(181, 198, 235)
            def endColor = new Color(255, 255, 255)
            for (def i = 0; i <= maxDepth; i++) {
                groupColors.add(blendColors(startColor, endColor, i / maxDepth))
            }
        }

        // Add rows
        rows.eachWithIndex { rowMap, i ->
            // 1) Process data for this row into cells
            Row row = sheet.createRow(i)
            List cells = rowMap.data as List
            cells.eachWithIndex { data, colIndex ->
                Map metadata = meta[colIndex]
                Cell cell = row.createCell(colIndex)

                // Collect cell value, cell format, and cell type
                def value, format, type
                if (data instanceof Map) {
                    value = data?.value
                    format = data?.format ?: metadata.format
                    type = data?.type ?: metadata.type
                } else {
                    value = data
                    format = metadata.format
                    type = metadata.type
                }

                value = value?.toString()

                // Set cell data format (skipping column headers)
                // Cache style based on format and depth (for group colors) in order to prevent costly or prohibited
                // generation of cell styles on workbook (max. 64,000)
                if (i > 0 && format) {
                    int depth = rowMap.depth ?: 0
                    String styleKey = format + '|' + depth.toString()
                    if (!styles[styleKey]) {
                        styles[styleKey] = registerCellStyleForFormat(wb, format, grouped ? groupColors[depth] : null)
                    }
                    cell.setCellStyle(styles[styleKey])
                }

                if (i == 0 || !value) {
                    // Column headers and empty values ignore metadata
                    cell.setCellValue(value)
                } else {
                    // Set cell value using type (FieldType from Field.js), otherwise default to text
                    try {
                        if (type == FieldType.DATE) {
                            // Note that the format string for SimpleDateFormat (called here using Groovy's
                            // DateUtilStaticExtension) is slightly different from js and excel date formatting
                            value = Date.parse('yyyy-MM-dd HH:mm:ss', value)
                        } else if (type == FieldType.LOCAL_DATE) {
                            // Defaults to ISO local date format, which is 'yyyy-MM-dd'
                            value = LocalDate.parse(value)
                        } else if (type == FieldType.INT) {
                            value = value.toLong()
                        } else if (type == FieldType.NUMBER) {
                            value = value.toDouble()
                        } else if (type == FieldType.BOOL) {
                            value = value.toBoolean()
                        }
                    } catch (Exception ex) {
                        if (valueParseFailures < 100) {
                            logTrace("Error parsing value $value for declared type ${type} and format ${format}", ex.message)
                        }
                        valueParseFailures++
                    }
                    cell.setCellValue(value)
                }

            }

            // 2) Create groups for Excel tree affordance
            int depth = rowMap.depth
            int prevDepth = i == 0 ? 0 : rows[i - 1].depth
            int nextDepth = i == rows.size() - 1 ? 0 : rows[i + 1].depth

            if (depth > prevDepth) {
                // Open new group
                pendingGroups.add([start: i, depth: depth])
            }

            while (pendingGroups) {
                // Close any completed groups
                def group = pendingGroups.last()
                if (group.depth <= nextDepth) break
                group.end = i
                completedGroups << pendingGroups.removeLast()
            }
        }

        if (valueParseFailures) {
            logWarn("Errors encountered during parsing for grid export - failed to parse $valueParseFailures cell values.")
        }

        if (asTable && completedGroups.size()) {
            // Use the top row of the group as the summary when collapsed (i.e. same as TreePanel)
            sheet.setRowSumsBelow(false)
            // Add groups to the sheet
            completedGroups.each { sheet.groupRow(it.start, it.end) }
        }

        // Auto-width columns to fit content
        if (!useStreamingAPI) {
            for (int i = 0; i < tableColumns; i++) {
                if (definedWidthColumns.contains(i)) {
                    int colWidth = meta.get(i).width * 256
                    sheet.setColumnWidth(i, colWidth)
                } else {
                    sheet.autoSizeColumn(i)
                }
            }
        }

        // Freeze top row
        sheet.createFreezePane(0, 1)
    }

    // Sheet names that Excel accepts, unique ignoring case. A blank name becomes `Sheet N`. In a
    // workbook with more than one report, each sheet of a report is named `Report - Name`.
    private List<String> uniqueSheetNames(List<Map> sheets) {
        boolean multiReport = sheets.collect { reportOf(it) }.findAll().unique().size() > 1
        Set<String> used = []
        sheets.withIndex().collect { Map sheet, int i ->
            String name = (sheet.name as String)?.trim() ?: "Sheet ${i + 1}",
                report = reportOf(sheet)
            if (multiReport && report) name = withReportPrefix(report, name)

            def base = WorkbookUtil.createSafeSheetName(name),
                ret = base
            for (int n = 2; used.contains(ret.toLowerCase()); n++) {
                def suffix = " (${n})"
                ret = base.take(MAX_SHEET_NAME_LENGTH - suffix.length()) + suffix
            }
            used << ret.toLowerCase()
            return ret
        }
    }

    // `Report - Name`, shortening the report first so the name stays whole where it can. The report
    // keeps at least MIN_REPORT_PREFIX_LENGTH characters, and Excel's limit then cuts the name.
    private String withReportPrefix(String report, String name) {
        def ret = "${report}${REPORT_SEPARATOR}${name}".toString()
        if (ret.length() <= MAX_SHEET_NAME_LENGTH) return ret

        int room = Math.max(MAX_SHEET_NAME_LENGTH - REPORT_SEPARATOR.length() - name.length(), MIN_REPORT_PREFIX_LENGTH)
        if (report.length() > room) report = report.take(room - 1) + '…'
        return report + REPORT_SEPARATOR + name
    }

    // One tab colour per distinct `report`, in order of first appearance.
    private Map<String, Color> tabColorsByReport(List<Map> sheets) {
        List reports = sheets.collect { reportOf(it) }.findAll().unique()
        reports.withIndex().collectEntries { report, int i -> [report, TAB_COLORS[i % TAB_COLORS.size()]] }
    }

    // A sheet's report, trimmed, or null if blank.
    private String reportOf(Map sheet) {
        (sheet.report as String)?.trim() ?: null
    }

    private void noteExport() {
        lastExportDate = new Date()
        exportCount++
    }

    private XSSFCellStyle registerCellStyleForFormat(wb, format, colorGroup) {
        XSSFCellStyle style = wb.createCellStyle()
        if (format == ExcelFormat.LONG_TEXT) style.setWrapText(true)
        style.setVerticalAlignment(VerticalAlignment.CENTER)
        style.setDataFormat(wb.createDataFormat().getFormat(format.toString()))

        // If rendering grouped data into a table, set background color based on depth.
        // Note the confusing use of `ForegroundColor` to set background color below. This is because
        // Excel thinks of background colors as patterned "Fills", which each have their own
        // background and foreground colors. A solid background is `FillPatternType.SOLID_FOREGROUND`.
        if (colorGroup) {
            style.setFillForegroundColor(new XSSFColor(colorGroup, new DefaultIndexedColorMap()))
            style.setFillPattern(FillPatternType.SOLID_FOREGROUND)
        }

        return style
    }

    private Color blendColors(Color c1, Color c2, ratio) {
        if (ratio <= 0) return c1
        if (ratio >= 1) return c2

        def iRatio = 1 - ratio;
        int r = (c1.red * iRatio) + (c2.red * ratio)
        int g = (c1.green * iRatio) + (c2.green * ratio)
        int b = (c1.blue * iRatio) + (c2.blue * ratio)

        return new Color(r, g, b)
    }

    private byte[] renderCSVFile(List rows) {
        rows = rows.collectNested { it != null && it.data != null ? it.data.toList() : '' }
        File temp = File.createTempFile('temp', '.csv')
        temp.withWriter('UTF-8') {out ->
            rows.each { row ->
                // Replace double quotes as a pair of double quotes ("") - this to allow
                // proper parsing by Excel back into a single double quote
                row = row.collect { it ? '"' + it.replace('"', '""') + '"' : '""' }
                out.writeLine(row.join(','))
            }
        }

        byte[] ret = temp.getBytes()
        temp.delete()

        return ret
    }

    private ExportConfig getConfig() {
        configService.getObject(ExportConfig)
    }


    Map getAdminStats() {
        return [
            config: configForAdminStats('xhExportConfig'),
            exportCount: exportCount,
            lastExportDate: lastExportDate
        ]
    }

}
