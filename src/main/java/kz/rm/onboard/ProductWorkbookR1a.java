package kz.rm.onboard;

import kz.rm.validation.RmValidationRules;
import kz.rm.validation.SafeTextValidator;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddressList;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.*;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.*;

/**
 * R1A development-only codec for INITIAL_CREATE. No Spring bean, repository,
 * HTTP endpoint, actor, authorization decision, executable preview or owner write.
 * The future application boundary must admit the caller and supply scoped groups.
 */
public final class ProductWorkbookR1a {
    public static final String TEMPLATE_ID = "RM-PRODUCT-XLSX-01";
    public static final int MAX_BYTES = 5 * 1024 * 1024;
    public static final int MAX_ROWS = 1000;
    public static final int MAX_COLUMNS = 50;
    private static final int MAX_ISSUES = 1000;
    private static final List<String> KEYS = List.of("sku","title","modelCode","groupCode","unitPrice","quantityDelta");
    private static final Set<String> SHEETS = Set.of("RM_DATA","RM_META","RM_DICT","RM_GUIDE","RM_ERRORS");
    private static final Set<String> REQUIRED_SHEETS = Set.of("RM_DATA","RM_META","RM_DICT","RM_GUIDE");
    private static final Map<String,List<String>> LABELS = Map.of(
        "ru",List.of("Артикул *","Название *","Модель","Код группы","Цена KZT","Количество прихода"),
        "kk",List.of("Артикул *","Атауы *","Модель","Топ коды","Бағасы KZT","Кіріс саны"),
        "en",List.of("SKU *","Title *","Model","Group code","Price KZT","Receipt quantity"));
    private static final Map<String,List<String>> GUIDE = Map.of(
        "ru",List.of("Заполните RM_DATA со строки 3. Артикул и название обязательны.",
            "Артикулы вводите текстом, чтобы сохранить ведущие нули. Категория — код из RM_DICT.",
            "Цена в KZT, не цена витрины. Количество — приход, не абсолютный остаток. Пусто — нет операции.",
            "Точные числа с более чем 15 значащими цифрами вводите текстом. Формулы запрещены.",
            "Новые товары остаются черновиками. Загрузка не публикует товары."),
        "kk",List.of("RM_DATA парағын 3-жолдан толтырыңыз. Артикул мен атау міндетті.",
            "Бастапқы нөлдерді сақтау үшін артикулды мәтін ретінде енгізіңіз. Топ коды RM_DICT парағында.",
            "Баға KZT, витрина бағасы емес. Саны — кіріс, жалпы қалдық емес. Бос ұяшық — әрекет жоқ.",
            "15-тен көп мәнді цифры бар дәл сандарды мәтінмен енгізіңіз. Формулаларға тыйым салынады.",
            "Жаңа тауарлар жоба күйінде қалады. Жүктеу жарияламайды."),
        "en",List.of("Fill RM_DATA from row 3. SKU and title are required.",
            "Enter SKUs as text to preserve leading zeros. Use group codes from RM_DICT.",
            "Price is catalogue KZT, not an offer price. Quantity is a receipt, not on-hand. Blank means no action.",
            "Enter exact numbers with more than 15 significant digits as text. Formulas are prohibited.",
            "New products remain drafts. Import does not publish products."));

    public record Group(String code,String label) {}
    public record TemplateContext(String locale,String marker,List<Group> groups) {
        public TemplateContext { groups=List.copyOf(groups); }
    }
    public enum Code { XLSX_INVALID_FORMAT, XLSX_LIMIT_EXCEEDED, XLSX_UNSUPPORTED_VERSION,
        XLSX_UNSAFE_CONTENT, XLSX_INVALID_LAYOUT, FIELD_REQUIRED, FIELD_INVALID,
        DECIMAL_OUT_OF_RANGE, SKU_DUPLICATE_IN_FILE, ZERO_PRICE, TEMPLATE_CONTEXT_CHANGED, XLSX_SCAN_DENIED, XLSX_BUSY }
    public enum Severity { ERROR, WARNING }
    public record Issue(int rowNo,String field,Code code,Severity severity) {}
    public record ProductRow(int rowNo,String sku,String title,String modelCode,String groupCode,
                             BigDecimal unitPrice,BigDecimal quantityDelta) {}
    /** Normalized structural input only. Never means READY or grants apply authority. */
    public record Parsed(List<ProductRow> rows,List<Issue> issues,boolean truncated) {
        public Parsed { rows=List.copyOf(rows);issues=List.copyOf(issues); }
        public boolean structurallyValid() {
            return !truncated && !rows.isEmpty() && issues.stream().noneMatch(i->i.severity()==Severity.ERROR);
        }
    }
    public static final class WorkbookRejected extends IllegalArgumentException {
        private final Code code;
        public WorkbookRejected(Code code){super(code.name());this.code=code;}
        public Code code(){return code;}
    }
    private static WorkbookRejected reject(Code code){return new WorkbookRejected(code);}

    public byte[] template(TemplateContext ctx) {
        if(ctx==null||ctx.locale()==null||!LABELS.containsKey(ctx.locale())||ctx.marker()==null
                ||ctx.marker().isBlank()||ctx.marker().length()>240)
            throw new IllegalArgumentException("Invalid template context");
        SafeTextValidator.requireSafe(ctx.marker());
        if(ctx.groups().size()>MAX_ROWS)throw reject(Code.XLSX_LIMIT_EXCEEDED);
        var groups=new TreeMap<String,String>();
        for(Group g:ctx.groups()){
            if(g==null||g.code()==null||!g.code().matches("[A-Z0-9][A-Z0-9._/-]{0,79}")
                    ||g.label()==null||g.label().isBlank()||g.label().length()>240)
                throw new IllegalArgumentException("Invalid scoped group");
            SafeTextValidator.requireSafe(g.label());
            if(groups.putIfAbsent(g.code(),g.label())!=null)throw new IllegalArgumentException("Duplicate scoped group");
        }
        try(var book=new XSSFWorkbook();var output=new ByteArrayOutputStream()){
            var data=book.createSheet("RM_DATA");
            var meta=book.createSheet("RM_META");
            var dict=book.createSheet("RM_DICT");
            var guide=book.createSheet("RM_GUIDE");
            write(data.createRow(0),KEYS);
            Row labels=data.createRow(1);
            write(labels,LABELS.get(ctx.locale()));
            var required=book.createCellStyle();
            required.setFillForegroundColor(IndexedColors.LIGHT_YELLOW.getIndex());
            required.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            labels.getCell(0).setCellStyle(required);labels.getCell(1).setCellStyle(required);
            var text=book.createCellStyle();
            text.setDataFormat(book.createDataFormat().getFormat("@"));
            for(int col=0;col<4;col++)data.setDefaultColumnStyle(col,text);
            for(int col=0;col<KEYS.size();col++)data.setColumnWidth(col,(col==1?42:23)*256);
            data.createFreezePane(0,2);
            write(meta.createRow(0),List.of("templateId",TEMPLATE_ID));
            write(meta.createRow(1),List.of("templateVersion","1"));
            write(meta.createRow(2),List.of("locale",ctx.locale()));
            write(meta.createRow(3),List.of("mode","INITIAL_CREATE"));
            write(meta.createRow(4),List.of("contextMarker",ctx.marker()));
            write(dict.createRow(0),List.of("groupCode","label"));
            int index=1;
            for(var e:groups.entrySet())write(dict.createRow(index++),List.of(e.getKey(),e.getValue()));
            dict.setDefaultColumnStyle(0,text);dict.setColumnWidth(0,24*256);dict.setColumnWidth(1,45*256);
            if(!groups.isEmpty()){
                Name name=book.createName();
                name.setNameName("RM_GROUP_CODES");
                name.setRefersToFormula("RM_DICT!$A$2:$A$"+index);
                DataValidationHelper helper=data.getDataValidationHelper();
                var validation=helper.createValidation(helper.createFormulaListConstraint("RM_GROUP_CODES"),
                        new CellRangeAddressList(2,MAX_ROWS+1,3,3));
                validation.setEmptyCellAllowed(true);validation.setShowErrorBox(true);
                data.addValidationData(validation);
            }
            int row=0;
            for(String line:GUIDE.get(ctx.locale()))write(guide.createRow(row++),List.of(line));
            write(guide.createRow(row),List.of("000123","Example product","MODEL-01","","123.45","2.5"));
            guide.setColumnWidth(0,110*256);
            book.write(output);
            byte[] bytes=output.toByteArray();
            if(bytes.length>MAX_BYTES)throw reject(Code.XLSX_LIMIT_EXCEEDED);
            return bytes;
        }catch(IOException e){throw new IllegalStateException("XLSX_TEMPLATE_UNAVAILABLE");}
    }
    private static void write(Row row,List<String> values){
        for(int i=0;i<values.size();i++)row.createCell(i,CellType.STRING).setCellValue(values.get(i));
    }

    public Parsed parse(byte[] input,String expectedLocale){
        return parseInternal(input,expectedLocale,null);
    }

    /** Expected marker comes only from the trusted server-side intent/context.
     * Equality is a consistency check, never authentication or a grant. */
    public Parsed parseBound(byte[] input,String expectedLocale,String expectedMarker){
        if(expectedMarker==null||expectedMarker.isBlank()||expectedMarker.length()>240)
            throw new IllegalArgumentException("Expected template context required");
        return parseInternal(input,expectedLocale,expectedMarker);
    }

    private Parsed parseInternal(byte[] input,String expectedLocale,String expectedMarker){
        if(expectedLocale==null||!LABELS.containsKey(expectedLocale))
            throw new IllegalArgumentException("Invalid locale");
        // Inspect actual streamed bytes and repackage only approved OOXML parts
        // before POI sees them. Never change global POI ZipSecureFile limits.
        byte[] safe=ProductWorkbookZip.preflight(input);
        try(var book=new XSSFWorkbook(new ByteArrayInputStream(safe))){
            var names=new HashSet<String>();
            for(Sheet sheet:book){
                if(!SHEETS.contains(sheet.getSheetName())||!names.add(sheet.getSheetName()))
                    throw reject(Code.XLSX_INVALID_LAYOUT);
            }
            if(!names.containsAll(REQUIRED_SHEETS))throw reject(Code.XLSX_INVALID_LAYOUT);
            verifyMeta(book.getSheet("RM_META"),expectedLocale,expectedMarker);
            Sheet data=book.getSheet("RM_DATA");
            int dataIndex=book.getSheetIndex(data);
            if(book.isSheetHidden(dataIndex)||book.isSheetVeryHidden(dataIndex)||data.getNumMergedRegions()!=0)
                throw reject(Code.XLSX_INVALID_LAYOUT);
            if(data.getLastRowNum()>MAX_ROWS+1)throw reject(Code.XLSX_LIMIT_EXCEEDED);
            Row machine=data.getRow(0), labels=data.getRow(1);
            if(machine==null||labels==null||machine.getLastCellNum()!=KEYS.size()
                    ||labels.getLastCellNum()!=KEYS.size())throw reject(Code.XLSX_INVALID_LAYOUT);
            for(int i=0;i<KEYS.size();i++){
                if(!KEYS.get(i).equals(stringCell(machine.getCell(i)))
                        ||stringCell(labels.getCell(i)).isBlank())
                    throw reject(Code.XLSX_INVALID_LAYOUT);
                if(data.isColumnHidden(i))throw reject(Code.XLSX_INVALID_LAYOUT);
            }
            var out=new ArrayList<ProductRow>();
            var issues=new Issues();
            var skuRows=new HashMap<String,List<Integer>>();
            for(int i=2;i<=data.getLastRowNum();i++){
                Row row=data.getRow(i);
                if(row==null)continue;
                if(row.getLastCellNum()>MAX_COLUMNS)throw reject(Code.XLSX_LIMIT_EXCEEDED);
                for(int col=KEYS.size();col<row.getLastCellNum();col++)
                    if(!blank(row.getCell(col)))throw reject(Code.XLSX_INVALID_LAYOUT);
                boolean populated=false;
                for(int col=0;col<KEYS.size();col++)if(!blank(row.getCell(col)))populated=true;
                if(!populated)continue;
                int no=i+1;
                if(row.getZeroHeight())issues.error(no,"row",Code.XLSX_INVALID_LAYOUT);
                String sku=readText(row,0,true,true,80,issues);
                String title=readText(row,1,true,false,240,issues);
                String model=readText(row,2,false,true,80,issues);
                String group=readText(row,3,false,false,80,issues);
                if(group!=null&&!group.matches("[A-Z0-9][A-Z0-9._/-]{0,79}")){
                    issues.error(no,"groupCode",Code.FIELD_INVALID);group=null;
                }
                BigDecimal price=decimal(row,4,issues), qty=decimal(row,5,issues);
                if(price!=null&&price.signum()==0)issues.add(no,KEYS.get(4),Code.ZERO_PRICE,Severity.WARNING);
                if(qty!=null&&qty.signum()==0)qty=null;
                if(sku!=null)skuRows.computeIfAbsent(sku,k->new ArrayList<>()).add(no);
                out.add(new ProductRow(no,sku,title,model,group,price,qty));
            }
            if(out.isEmpty())issues.error(0,"file",Code.FIELD_REQUIRED);
            skuRows.values().stream().filter(list->list.size()>1).flatMap(List::stream).sorted()
                    .forEach(no->issues.error(no,"sku",Code.SKU_DUPLICATE_IN_FILE));
            issues.values.sort(Comparator.comparingInt(Issue::rowNo)
                    .thenComparingInt(x->{int pos=KEYS.indexOf(x.field());return pos<0?KEYS.size():pos;})
                    .thenComparing(Issue::code));
            return new Parsed(out,issues.values,issues.truncated);
        }catch(WorkbookRejected e){throw e;}
        catch(IOException|RuntimeException e){throw reject(Code.XLSX_INVALID_FORMAT);}
    }

    private static void verifyMeta(Sheet sheet,String locale,String expectedMarker){
        if(sheet.getLastRowNum()>20)throw reject(Code.XLSX_INVALID_LAYOUT);
        var meta=new HashMap<String,String>();
        for(Row row:sheet){
            if(row.getLastCellNum()!=2)throw reject(Code.XLSX_INVALID_LAYOUT);
            if(meta.putIfAbsent(stringCell(row.getCell(0)),stringCell(row.getCell(1)))!=null)
                throw reject(Code.XLSX_INVALID_LAYOUT);
        }
        if(!TEMPLATE_ID.equals(meta.get("templateId"))||!"1".equals(meta.get("templateVersion")))
            throw reject(Code.XLSX_UNSUPPORTED_VERSION);
        if(!"INITIAL_CREATE".equals(meta.get("mode"))||!locale.equals(meta.get("locale"))
                ||meta.getOrDefault("contextMarker","").isBlank())
            throw reject(Code.XLSX_INVALID_LAYOUT);
        String marker=meta.get("contextMarker");
        if(marker.length()>240)throw reject(Code.XLSX_INVALID_LAYOUT);
        SafeTextValidator.requireSafe(marker);
        if(expectedMarker!=null&&!expectedMarker.equals(marker))
            throw reject(Code.TEMPLATE_CONTEXT_CHANGED);
        // The marker, dictionary and all other metadata remain non-authoritative.
    }
    private static String stringCell(Cell cell){
        if(cell==null||cell.getCellType()!=CellType.STRING)throw reject(Code.XLSX_INVALID_LAYOUT);
        return cell.getStringCellValue();
    }
    private static boolean blank(Cell cell){
        return cell==null||cell.getCellType()==CellType.BLANK
                ||(cell.getCellType()==CellType.STRING&&cell.getStringCellValue().isBlank()
                   &&cell.getStringCellValue().codePoints().noneMatch(Character::isISOControl));
    }
    private static String readText(Row row,int col,boolean required,boolean code,int max,Issues issues){
        Cell cell=row.getCell(col);int no=row.getRowNum()+1;String field=KEYS.get(col);
        if(blank(cell)){if(required)issues.error(no,field,Code.FIELD_REQUIRED);return null;}
        if(cell.getCellType()!=CellType.STRING){issues.error(no,field,Code.FIELD_INVALID);return null;}
        try{
            String raw=cell.getStringCellValue();
            SafeTextValidator.requireSafe(raw);
            String value=raw.trim();
            if(code)value=Normalizer.normalize(value,Normalizer.Form.NFC).toUpperCase(Locale.ROOT);
            if(value.isBlank()||value.length()>max||(code&&!value.matches("[A-Z0-9][A-Z0-9._/-]{0,79}")))
                throw new IllegalArgumentException();
            return value;
        }catch(IllegalArgumentException e){issues.error(no,field,Code.FIELD_INVALID);return null;}
    }
    private static BigDecimal decimal(Row row,int col,Issues issues){
        Cell cell=row.getCell(col);int no=row.getRowNum()+1;String field=KEYS.get(col);
        if(blank(cell))return null;
        try{
            boolean numeric=cell.getCellType()==CellType.NUMERIC;
            String raw;
            if(numeric){
                if(DateUtil.isCellDateFormatted(cell))throw new IllegalArgumentException();
                raw=((XSSFCell)cell).getRawValue();
                if(raw==null||raw.length()>80||!raw.matches("[+-]?[0-9]+(?:\\.[0-9]+)?(?:[Ee][+-]?[0-9]{1,3})?"))
                    throw new IllegalArgumentException();
            }else if(cell.getCellType()==CellType.STRING){
                SafeTextValidator.requireSafe(cell.getStringCellValue());
                raw=cell.getStringCellValue().trim();
                if(raw.length()>80||!raw.matches("-?[0-9]+(?:[.,][0-9]+)?"))
                    throw new IllegalArgumentException();
                raw=raw.replace(',','.');
            }else throw new IllegalArgumentException();
            BigDecimal amount=new BigDecimal(raw);
            if(Math.abs((long)amount.scale())>1000)throw new IllegalArgumentException();
            amount=amount.stripTrailingZeros();
            if(amount.signum()<0||!RmValidationRules.fitsNumeric19_4(amount)
                    ||(numeric&&amount.precision()>15)){
                issues.error(no,field,Code.DECIMAL_OUT_OF_RANGE);return null;
            }
            return amount.scale()<0?amount.setScale(0):amount;
        }catch(IllegalArgumentException e){issues.error(no,field,Code.FIELD_INVALID);return null;}
    }
    private static final class Issues {
        final List<Issue> values=new ArrayList<>();boolean truncated;
        void error(int row,String field,Code code){add(row,field,code,Severity.ERROR);}
        void add(int row,String field,Code code,Severity severity){
            if(values.size()<MAX_ISSUES)values.add(new Issue(row,field,code,severity));
            else truncated=true;
        }
    }

    /**
     * Rebuild a safe diagnostic workbook from a structurally admitted input.
     * No user-supplied workbook part, metadata, named range or formula is copied.
     * All metadata and dictionary values come from the trusted context.
     * Invalid numeric cells are left blank rather than silently converting
     * unreliable Excel numbers to apparently exact text.
     */
    public byte[] errorWorkbook(byte[] source,TemplateContext trustedContext){
        if(source==null||source.length>MAX_BYTES)throw reject(Code.XLSX_LIMIT_EXCEEDED);
        byte[] snapshot=source.clone();
        try{
            Parsed parsed=parseBound(snapshot,trustedContext.locale(),trustedContext.marker());
            if(parsed.structurallyValid()&&parsed.issues().isEmpty())
                throw new IllegalArgumentException("No diagnostics to export");
            byte[] approved=ProductWorkbookZip.preflight(snapshot);
            try(var original=new XSSFWorkbook(new ByteArrayInputStream(approved));
                var output=new XSSFWorkbook(new ByteArrayInputStream(template(trustedContext)));
                var bytes=new ByteArrayOutputStream()){
                Sheet data=output.getSheet("RM_DATA");
                Sheet input=original.getSheet("RM_DATA");
                for(ProductRow p:parsed.rows()){
                    Row from=input.getRow(p.rowNo()-1),to=data.createRow(p.rowNo()-1);
                    // Unhide all rebuilt rows: the issue remains in RM_ERRORS,
                    // but the employee can see and correct the offending row.
                    for(int col=0;col<KEYS.size();col++){
                        Cell cell=from.getCell(col);
                        if(blank(cell))continue;
                        if(cell.getCellType()==CellType.STRING){
                            String raw=cell.getStringCellValue();
                            if(raw.length()>240)continue;
                            try{SafeTextValidator.requireSafe(raw);}
                            catch(IllegalArgumentException unsafe){continue;}
                            to.createCell(col,CellType.STRING).setCellValue(raw);
                        }else if(cell.getCellType()==CellType.NUMERIC&&col>=4){
                            BigDecimal value=decimal(from,col,new Issues());
                            if(value!=null)to.createCell(col,CellType.STRING).setCellValue(value.toPlainString());
                        }
                    }
                }
                Sheet errors=output.createSheet("RM_ERRORS");
                write(errors.createRow(0),List.of("rowNo","field","code","severity","localizedMessage"));
                int i=1;
                for(Issue issue:parsed.issues()){
                    Row row=errors.createRow(i++);
                    row.createCell(0).setCellValue(issue.rowNo());
                    for(int j=1;j<=4;j++)row.createCell(j,CellType.STRING).setCellValue(switch(j){
                        case 1->issue.field();case 2->issue.code().name();
                        case 3->issue.severity().name();default->message(issue,trustedContext.locale());
                    });
                }
                if(parsed.truncated())write(errors.createRow(i),List.of("0","file","DIAGNOSTICS_TRUNCATED","ERROR",
                    switch(trustedContext.locale()){
                        case "ru"->"Часть ошибок не показана. Исправьте файл и проверьте повторно.";
                        case "kk"->"Қателердің бір бөлігі көрсетілмеді. Файлды түзетіп, қайта тексеріңіз.";
                        default->"Some issues are omitted. Correct the file and validate again.";
                    }));
                errors.createFreezePane(0,1);
                errors.setColumnWidth(4,75*256);
                output.write(bytes);
                byte[] result=bytes.toByteArray();
                if(result.length>MAX_BYTES)throw reject(Code.XLSX_LIMIT_EXCEEDED);
                return result;
            }catch(IOException e){throw new IllegalStateException("XLSX_DIAGNOSTICS_UNAVAILABLE");}
        }finally{Arrays.fill(snapshot,(byte)0);}
    }
    private static String message(Issue issue,String locale){
        return switch(locale){
            case "ru"->switch(issue.code()){
                case FIELD_REQUIRED->"Обязательное поле не заполнено.";
                case FIELD_INVALID->"Недопустимое значение или тип ячейки.";
                case DECIMAL_OUT_OF_RANGE->"Недопустимая точность, знак или диапазон числа.";
                case SKU_DUPLICATE_IN_FILE->"Артикул повторяется в файле.";
                case ZERO_PRICE->"Указана нулевая цена.";
                case XLSX_INVALID_LAYOUT->"Проверьте скрытую строку и структуру листа.";
                default->"Проверьте значение и повторите проверку.";
            };
            case "kk"->switch(issue.code()){
                case FIELD_REQUIRED->"Міндетті өріс толтырылмаған.";
                case FIELD_INVALID->"Ұяшықтың мәні немесе түрі жарамсыз.";
                case DECIMAL_OUT_OF_RANGE->"Санның дәлдігі, таңбасы немесе ауқымы жарамсыз.";
                case SKU_DUPLICATE_IN_FILE->"Артикул файлда қайталанады.";
                case ZERO_PRICE->"Нөлдік баға көрсетілген.";
                case XLSX_INVALID_LAYOUT->"Жасырын жолды және парақ құрылымын тексеріңіз.";
                default->"Мәнді түзетіп, қайта тексеріңіз.";
            };
            default->switch(issue.code()){
                case FIELD_REQUIRED->"Required field is missing.";
                case FIELD_INVALID->"Invalid cell value or type.";
                case DECIMAL_OUT_OF_RANGE->"Number precision, sign or range is invalid.";
                case SKU_DUPLICATE_IN_FILE->"SKU occurs more than once in the file.";
                case ZERO_PRICE->"Zero price was specified.";
                case XLSX_INVALID_LAYOUT->"Check the hidden row and worksheet layout.";
                default->"Correct the value and validate again.";
            };
        };
    }

}
