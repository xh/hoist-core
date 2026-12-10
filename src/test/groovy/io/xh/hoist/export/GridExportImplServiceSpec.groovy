/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.export

import grails.testing.services.ServiceUnitTest
import io.xh.hoist.exception.RoutineRuntimeException
import io.xh.hoist.test.HoistUnitTest
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.xssf.usermodel.XSSFSheet
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import spock.lang.Specification

/**
 * Tests {@link GridExportImplService} by reading its Excel output back with POI and its CSV
 * output as text. Rows follow the hoist-react export payload: the first row holds the headers,
 * each row has `data` and `depth`, and `meta` describes each column.
 */
class GridExportImplServiceSpec extends Specification implements ServiceUnitTest<GridExportImplService>, HoistUnitTest {

    static final List META = [
        [type: 'string'],
        [type: 'int', format: '#,##0', width: 20],
        [type: 'number', format: '0.00'],
        [type: 'bool'],
        [type: 'date', format: 'yyyy-mm-dd hh:mm'],
        [type: 'localDate', format: 'yyyy-mm-dd'],
    ]

    static final List ROWS = [
        [data: ['Name', 'Qty', 'Price', 'Active', 'Updated', 'Day'], depth: 0],
        [data: ['Widget', '5', '1.5', 'true', '2026-01-02 03:04:05', '2026-01-02'], depth: 0],
        [data: ['Gadget', '', 'x', null, 'not a date', ''], depth: 0],
    ]

    def setup() {
        testConfigService.registerTypedConfig('xhExportConfig', ExportConfig)
    }

    //-------------------
    // Excel
    //-------------------
    def 'excel export writes headers and typed cells, and reads back with POI'() {
        when:
        def ret = service.getBytesForRender(type: 'excel', filename: 'report', rows: ROWS, meta: META)
        def sheet = sheetOf(ret.file)

        then:
        ret.contentType == 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
        ret.fileName == 'report.xlsx'
        sheet.sheetName == 'Export'
        (0..5).collect { sheet.getRow(0).getCell(it).stringCellValue } == ROWS[0].data

        and: 'declared types drive the cell type'
        with(sheet.getRow(1)) {
            getCell(0).stringCellValue == 'Widget'
            getCell(1).cellType == CellType.NUMERIC
            getCell(1).numericCellValue == 5d
            getCell(2).numericCellValue == 1.5d
            getCell(3).cellType == CellType.BOOLEAN
            getCell(3).booleanCellValue
            getCell(4).cellType == CellType.NUMERIC
            getCell(4).dateCellValue.format('yyyy-MM-dd HH:mm:ss') == '2026-01-02 03:04:05'
            getCell(5).localDateTimeCellValue.toLocalDate().toString() == '2026-01-02'
        }

        and: 'formats are applied to data cells only'
        sheet.getRow(1).getCell(1).cellStyle.dataFormatString == '#,##0'
        sheet.getRow(1).getCell(2).cellStyle.dataFormatString == '0.00'
        sheet.getRow(0).getCell(1).cellStyle.dataFormatString == 'General'

        and: 'a declared width is honored, the top row is frozen, and no table is created'
        sheet.getColumnWidth(1) == 20 * 256
        sheet.paneInformation.horizontalSplitPosition == 1
        sheet.tables.isEmpty()
    }

    def 'values that do not parse for their type are written as text, and empty values carry no type'() {
        when:
        def sheet = sheetOf(service.getBytesForRender(type: 'excel', filename: 'r', rows: ROWS, meta: META).file)

        then:
        with(sheet.getRow(2)) {
            getCell(1).cellType == CellType.STRING
            getCell(1).stringCellValue == ''
            getCell(2).stringCellValue == 'x'
            getCell(3).cellType == CellType.BLANK
            getCell(4).stringCellValue == 'not a date'
        }
    }

    def 'per-cell maps override the column type and format'() {
        given:
        def rows = [
            [data: ['Mixed'], depth: 0],
            [data: [[value: '7', type: 'int', format: '0']], depth: 0],
            [data: [[value: 'seven']], depth: 0],
        ]

        when:
        def sheet = sheetOf(service.getBytesForRender(type: 'excel', filename: 'r', rows: rows, meta: [[type: 'string']]).file)

        then:
        sheet.getRow(1).getCell(0).numericCellValue == 7d
        sheet.getRow(1).getCell(0).cellStyle.dataFormatString == '0'
        sheet.getRow(2).getCell(0).stringCellValue == 'seven'
    }

    def 'excelTable export adds a filtered table and groups nested rows'() {
        given:
        def rows = [
            [data: ['Region', 'Sales'], depth: 0],
            [data: ['East', '10'], depth: 0],
            [data: ['NY', '6'], depth: 1],
            [data: ['Albany', '2'], depth: 2],
            [data: ['Boston', '4'], depth: 1],
            [data: ['West', '3'], depth: 0],
        ]

        when:
        def sheet = sheetOf(service.getBytesForRender(type: 'excelTable', filename: 'r.xlsx', rows: rows, meta: [[type: 'string'], [type: 'int']]).file)

        then:
        sheet.tables.size() == 1
        with(sheet.tables[0]) {
            name == 'ExportTable'
            CTTable.tableColumns.tableColumnList*.name == ['Region', 'Sales']
            CTTable.autoFilter.filterColumnList.size() == 2
            CTTable.tableStyleInfo.showRowStripes == false
        }

        and: 'children are outlined beneath their parent, with the parent row as the summary'
        (1..5).collect { sheet.getRow(it).CTRow.outlineLevel } == [0, 1, 2, 1, 0]
        !sheet.rowSumsBelow
    }

    def 'an export over the streaming threshold uses the streaming writer without table formatting'() {
        given:
        testConfigService.set('xhExportConfig', [streamingCellThreshold: 2])

        when:
        def sheet = sheetOf(service.getBytesForRender(type: 'excelTable', filename: 'r', rows: ROWS, meta: META).file)

        then:
        sheet.tables.isEmpty()
        sheet.getRow(1).getCell(0).stringCellValue == 'Widget'
        sheet.getRow(1).getCell(1).numericCellValue == 5d
    }

    //-------------------
    // Workbooks
    //-------------------
    def 'a workbook renders one sheet per entry, in order, each with its own type'() {
        when:
        def wb = workbookOf(service.renderWorkbook([
            sheetSpec('Positions', 'excelTable'),
            sheetSpec('Trades', 'excel'),
            sheetSpec('Risk', 'excelTable')
        ]))

        then:
        sheetNames(wb) == ['Positions', 'Trades', 'Risk']
        wb.getSheet('Trades').tables.isEmpty()
        wb.getSheet('Positions').getRow(1).getCell(1).numericCellValue == 10d
        wb.getSheet('Trades').paneInformation.horizontalSplitPosition == 1
    }

    def 'each table in a workbook has a unique name and id'() {
        when:
        def wb = workbookOf(service.renderWorkbook([
            sheetSpec('Positions', 'excelTable'),
            sheetSpec('Trades', 'excel'),
            sheetSpec('Risk', 'excelTable')
        ]))
        def tables = [wb.getSheet('Positions'), wb.getSheet('Risk')].collect { it.tables[0].CTTable }

        then:
        tables*.name == ['ExportTable1', 'ExportTable3']
        tables*.displayName == ['ExportTable1', 'ExportTable3']
        tables*.id == [1L, 3L]
    }

    def 'sheet names are made safe for Excel and unique, ignoring case'() {
        given:
        def longName = 'A' * 40

        when:
        def wb = workbookOf(service.renderWorkbook(
            ['P&L: [Daily]?', 'Sales', 'SALES', '', null, longName, longName].collect { sheetSpec(it) }
        ))

        then:
        sheetNames(wb) == [
            'P&L   Daily  ',
            'Sales',
            'SALES (2)',
            'Sheet 4',
            'Sheet 5',
            'A' * 31,
            ('A' * 27) + ' (2)'
        ]
    }

    def 'sheets of one report share a tab colour, and sheets with no report keep the default'() {
        when:
        def wb = workbookOf(service.renderWorkbook([
            sheetSpec('Positions') + [report: 'Daily'],
            sheetSpec('Positions') + [report: 'Weekly'],
            sheetSpec('Trades') + [report: 'Daily'],
            sheetSpec('Notes')
        ]))
        def tabColor = { String name -> wb.getSheet(name).CTWorksheet.sheetPr?.tabColor?.rgb?.encodeHex()?.toString() }

        then:
        tabColor('Daily - Positions') != null
        tabColor('Daily - Positions') == tabColor('Daily - Trades')
        tabColor('Weekly - Positions') != tabColor('Daily - Positions')
        tabColor('Notes') == null
    }

    def 'reports are matched after trimming, for both tab colour and name'() {
        when:
        def wb = workbookOf(service.renderWorkbook([
            sheetSpec('Positions') + [report: 'Daily'],
            sheetSpec('Trades') + [report: 'Daily '],
            sheetSpec('Risk') + [report: 'Weekly'],
            sheetSpec('Notes') + [report: '  ']
        ]))
        def tabColor = { String name -> wb.getSheet(name).CTWorksheet.sheetPr?.tabColor?.rgb?.encodeHex()?.toString() }

        then:
        sheetNames(wb) == ['Daily - Positions', 'Daily - Trades', 'Weekly - Risk', 'Notes']
        tabColor('Daily - Positions') == tabColor('Daily - Trades')
        tabColor('Weekly - Risk') != tabColor('Daily - Positions')
        tabColor('Notes') == null
    }

    def 'sheet names carry their report only when the workbook holds more than one report'() {
        expect: 'one report - the file name already says which'
        sheetNames(workbookOf(service.renderWorkbook([
            sheetSpec('Winners') + [report: 'Trading'],
            sheetSpec('Losers') + [report: 'Trading']
        ]))) == ['Winners', 'Losers']

        and: 'several reports - each sheet of a report is prefixed, a sheet with no report is not'
        sheetNames(workbookOf(service.renderWorkbook([
            sheetSpec('Positions') + [report: 'Portfolio'],
            sheetSpec('Winners') + [report: 'Trading'],
            sheetSpec('') + [report: 'Trading'],
            sheetSpec('Notes')
        ]))) == ['Portfolio - Positions', 'Trading - Winners', 'Trading - Sheet 3', 'Notes']
    }

    def 'a long report prefix is shortened first, so the sheet name stays whole where it can'() {
        when:
        def names = sheetNames(workbookOf(service.renderWorkbook([
            sheetSpec('Positions by Sector') + [report: 'Daily Risk Summary'],
            sheetSpec('A' * 30) + [report: 'Portfolio Analytics'],
            sheetSpec('Trades') + [report: 'Blotter']
        ])))

        then:
        names[0] == 'Daily Ri… - Positions by Sector'
        names[1] == 'Portfol… - ' + ('A' * 20)
        names[2] == 'Blotter - Trades'
        names.every { it.length() <= 31 }
    }

    def 'sheets with no data rows are skipped, and a workbook with none renders nothing'() {
        given:
        def headerOnly = sheetSpec('Empty') + [rows: [[data: ['Name', 'Qty'], depth: 0]]]

        expect:
        sheetNames(workbookOf(service.renderWorkbook([sheetSpec('Positions'), headerOnly]))) == ['Positions']
        service.renderWorkbook([headerOnly]) == null

        when:
        service.getBytesForRender(filename: 'r', sheets: [headerOnly])

        then:
        thrown(RoutineRuntimeException)
    }

    def 'a workbook rejects a CSV sheet'() {
        when:
        service.renderWorkbook([sheetSpec('Positions'), sheetSpec('Trades', 'csv')])

        then:
        def e = thrown(RoutineRuntimeException)
        e.message.contains('csv')
    }

    def 'only a sheet over the streaming threshold loses its formatting'() {
        given:
        testConfigService.set('xhExportConfig', [streamingCellThreshold: 10])
        def dataRows = (1..10).collect { [data: ["Row $it".toString(), it.toString()], depth: 1] },
            big = sheetSpec('Big') + [rows: [[data: ['Name', 'Qty'], depth: 0]] + dataRows]

        when:
        def wb = workbookOf(service.renderWorkbook([big, sheetSpec('Small')]))

        then: 'sheets keep the order given, and the workbook opens on the first'
        sheetNames(wb) == ['Big', 'Small']
        wb.activeSheetIndex == 0
        wb.getSheetAt(0).selected
        !wb.getSheetAt(1).selected

        and: 'the big sheet streams, without a table, and keeps its values'
        wb.getSheet('Big').tables.isEmpty()
        wb.getSheet('Big').getRow(10).getCell(1).numericCellValue == 10d
        wb.getSheet('Big').paneInformation.horizontalSplitPosition == 1

        and: 'the small sheet keeps its table, formats and outline'
        wb.getSheet('Small').tables*.name == ['ExportTable2']
        wb.getSheet('Small').getRow(1).getCell(1).cellStyle.dataFormatString == '#,##0'
        wb.getSheet('Small').getRow(2).CTRow.outlineLevel == 2
    }

    def 'formatted sheets share the streaming threshold as one budget, in order'() {
        given: 'each sheet has 8 cells, under the threshold on its own'
        testConfigService.set('xhExportConfig', [streamingCellThreshold: 10])

        when:
        def wb = workbookOf(service.renderWorkbook([sheetSpec('First'), sheetSpec('Second')]))

        then: 'the first sheet fits and keeps its table, the second does not fit and streams'
        wb.getSheet('First').tables*.name == ['ExportTable1']
        wb.getSheet('Second').tables.isEmpty()
        wb.getSheet('Second').getRow(1).getCell(1).numericCellValue == 10d
        sheetNames(wb) == ['First', 'Second']
    }

    def 'a null streaming threshold streams every sheet, as it did before workbooks'() {
        given:
        testConfigService.set('xhExportConfig', [streamingCellThreshold: null])

        when:
        def single = sheetOf(service.getBytesForRender(type: 'excelTable', filename: 'r', rows: ROWS, meta: META).file)
        def wb = workbookOf(service.renderWorkbook([sheetSpec('First'), sheetSpec('Second')]))

        then:
        single.tables.isEmpty()
        wb.getSheet('First').tables.isEmpty()
        wb.getSheet('Second').tables.isEmpty()
    }

    def 'null entries are skipped, and null input renders nothing'() {
        expect:
        sheetNames(workbookOf(service.renderWorkbook([null, sheetSpec('Positions')]))) == ['Positions']
        service.renderWorkbook(null) == null
    }

    def 'tree records are outlined from their depth: roots at level 1, children at level 2'() {
        when:
        def sheet = workbookOf(service.renderWorkbook([sheetSpec('Tree')])).getSheet('Tree')

        then:
        (1..3).collect { sheet.getRow(it).CTRow.outlineLevel } == [1, 2, 1]
    }

    def 'getBytesForRender renders a sheets payload as an xlsx workbook, counted as one export'() {
        given:
        def countBefore = service.adminStats.exportCount

        when:
        def ret = service.getBytesForRender(filename: 'daily', sheets: [sheetSpec('Positions'), sheetSpec('Trades')])

        then:
        ret.contentType == 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
        ret.fileName == 'daily.xlsx'
        sheetNames(workbookOf(ret.file)) == ['Positions', 'Trades']
        service.adminStats.exportCount == countBefore + 1
    }

    //-------------------
    // CSV
    //-------------------
    def 'csv export quotes every value and doubles embedded quotes'() {
        given:
        def rows = [
            [data: ['Name', 'Note'], depth: 0],
            [data: ['Widget', 'Say "hi"'], depth: 0],
            [data: ['Gadget', ''], depth: 0],
        ]

        when:
        def ret = service.getBytesForRender(type: 'csv', filename: 'report.csv', rows: rows, meta: [[:], [:]])

        then:
        ret.contentType == 'text/csv'
        ret.fileName == 'report.csv'
        new String(ret.file, 'UTF-8').readLines() == ['"Name","Note"', '"Widget","Say ""hi"""', '"Gadget",""']
    }

    //-------------------
    // Misc
    //-------------------
    def 'an unsupported export type throws'() {
        when:
        service.getBytesForRender(type: 'pdf', filename: 'r', rows: ROWS, meta: META)

        then:
        def e = thrown(RuntimeException)
        e.message.contains('not supported')
    }

    //-------------------
    // Helpers
    //-------------------
    private static XSSFSheet sheetOf(byte[] bytes) {
        workbookOf(bytes).getSheet('Export')
    }

    private static XSSFWorkbook workbookOf(byte[] bytes) {
        new XSSFWorkbook(new ByteArrayInputStream(bytes))
    }

    private static List<String> sheetNames(XSSFWorkbook wb) {
        (0..<wb.numberOfSheets).collect { wb.getSheetName(it) }
    }

    // A sheet as hoist-react's getExportSheet() builds it: headers at depth 0, records from depth 1.
    private static Map sheetSpec(String name, String type = 'excelTable') {
        [
            name: name,
            type: type,
            meta: [[field: 'name', type: 'string'], [field: 'qty', type: 'int', format: '#,##0']],
            rows: [
                [data: ['Name', 'Qty'], depth: 0],
                [data: ['East', '10'], depth: 1],
                [data: ['NY', '6'], depth: 2],
                [data: ['West', '3'], depth: 1]
            ]
        ]
    }
}
