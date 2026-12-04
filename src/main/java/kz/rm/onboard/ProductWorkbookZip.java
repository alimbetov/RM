package kz.rm.onboard;

import javax.xml.stream.*;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import static kz.rm.onboard.ProductWorkbookR1a.*;

/** Strict, bounded OOXML package admission for the initial product workbook. */
final class ProductWorkbookZip {
    private ProductWorkbookZip(){}
    private static final int ENTRY_LIMIT=10*1024*1024, TOTAL_LIMIT=50*1024*1024;
    private static final int MAX_ENTRIES=256, MAX_ELEMENTS=400_000, MAX_CELLS_STRINGS=100_000;
    private static final String SPREADSHEET="http://schemas.openxmlformats.org/spreadsheetml/2006/main";
    private static final String REL="http://schemas.openxmlformats.org/package/2006/relationships";
    private static final String TYPES="http://schemas.openxmlformats.org/package/2006/content-types";
    private static final String OFFICE_REL="http://schemas.openxmlformats.org/officeDocument/2006/relationships/";
    private static final Set<String> REL_TYPES=Set.of(
        OFFICE_REL+"officeDocument",OFFICE_REL+"worksheet",OFFICE_REL+"styles",OFFICE_REL+"theme",
        OFFICE_REL+"sharedStrings",OFFICE_REL+"extended-properties",OFFICE_REL+"custom-properties",
        REL+"/metadata/core-properties",OFFICE_REL+"metadata/core-properties");
    private static final Set<String> CONTENT_TYPES=Set.of(
        "application/xml","application/vnd.openxmlformats-package.relationships+xml",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sharedStrings+xml",
        "application/vnd.openxmlformats-officedocument.theme+xml",
        "application/vnd.openxmlformats-package.core-properties+xml",
        "application/vnd.openxmlformats-officedocument.extended-properties+xml",
        "application/vnd.openxmlformats-officedocument.custom-properties+xml");

    static byte[] preflight(byte[] input){
        if(input==null||input.length<4||input[0]!='P'||input[1]!='K'||input[2]!=3||input[3]!=4)
            throw fail(Code.XLSX_INVALID_FORMAT);
        if(input.length>MAX_BYTES)throw fail(Code.XLSX_LIMIT_EXCEEDED);
        var names=new HashSet<String>();var budget=new Budget();
        // Repackage local streamed entries, discarding untrusted central-directory
        // metadata so the inspected content is exactly the content POI receives.
        try(var in=new ZipInputStream(new ByteArrayInputStream(input));
            var output=new ByteArrayOutputStream();var zip=new ZipOutputStream(output)){
            byte[] buffer=new byte[8192];int total=0;
            for(ZipEntry entry;(entry=in.getNextEntry())!=null;){
                String name=entry.getName();
                if(!names.add(name))throw fail(Code.XLSX_UNSAFE_CONTENT);
                if(names.size()>MAX_ENTRIES)throw fail(Code.XLSX_LIMIT_EXCEEDED);
                if(entry.isDirectory()||!allowed(name))throw fail(Code.XLSX_UNSAFE_CONTENT);
                var part=new ByteArrayOutputStream();int length=0;
                for(int n;(n=in.read(buffer))!=-1;){
                    length+=n;total+=n;
                    if(length>ENTRY_LIMIT||total>TOTAL_LIMIT)throw fail(Code.XLSX_LIMIT_EXCEEDED);
                    part.write(buffer,0,n);
                }
                byte[] xml=part.toByteArray();
                inspect(name,xml,budget);
                zip.putNextEntry(new ZipEntry(name));zip.write(xml);zip.closeEntry();
                in.closeEntry();
            }
            if(!names.containsAll(Set.of("[Content_Types].xml","_rels/.rels","xl/workbook.xml","xl/_rels/workbook.xml.rels")))
                throw fail(Code.XLSX_INVALID_FORMAT);
            zip.finish();
            return output.toByteArray();
        }catch(WorkbookRejected e){throw e;}
        catch(IOException|XMLStreamException|RuntimeException e){throw fail(Code.XLSX_INVALID_FORMAT);}
    }
    private static boolean allowed(String name){
        return Set.of("[Content_Types].xml","_rels/.rels","xl/workbook.xml","xl/_rels/workbook.xml.rels",
                    "xl/styles.xml","xl/sharedStrings.xml","docProps/core.xml","docProps/app.xml","docProps/custom.xml").contains(name)
                ||name.matches("xl/worksheets/sheet[1-9][0-9]{0,2}\\.xml")
                ||name.matches("xl/theme/theme[1-9][0-9]{0,2}\\.xml");
    }
    private static void inspect(String part,byte[] xml,Budget budget)throws XMLStreamException{
        XMLInputFactory factory=XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD,false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES,false);
        factory.setXMLResolver((publicId,systemId,base,namespace)->{throw new XMLStreamException("External entity denied");});
        XMLStreamReader reader=factory.createXMLStreamReader(new ByteArrayInputStream(xml));
        int depth=0;
        boolean worksheet=part.startsWith("xl/worksheets/");
        int lastRow=0,currentRow=0,lastColumn=0,validationDepth=0;
        boolean validationFormula1=false,validationFormula2=false;
        var names=new HashSet<String>();
        try{
            while(reader.hasNext()){
                int event=reader.next();
                if(event==XMLStreamConstants.DTD||event==XMLStreamConstants.ENTITY_REFERENCE)
                    throw fail(Code.XLSX_UNSAFE_CONTENT);
                if(event==XMLStreamConstants.END_ELEMENT){
                    if(worksheet&&SPREADSHEET.equals(reader.getNamespaceURI())&&"row".equals(reader.getLocalName()))currentRow=0;
                    if(validationDepth==depth&&SPREADSHEET.equals(reader.getNamespaceURI())&&"dataValidation".equals(reader.getLocalName())){
                        if(!validationFormula1)throw fail(Code.XLSX_UNSAFE_CONTENT);
                        validationDepth=0;
                    }
                    depth--;continue;
                }
                if(event!=XMLStreamConstants.START_ELEMENT)continue;
                if(++depth>64||++budget.elements>MAX_ELEMENTS||reader.getAttributeCount()>64)
                    throw fail(Code.XLSX_LIMIT_EXCEEDED);
                String local=reader.getLocalName(),ns=reader.getNamespaceURI();
                if(depth==1){
                    boolean valid=part.endsWith(".rels")?REL.equals(ns)&&"Relationships".equals(local):
                        part.equals("[Content_Types].xml")?TYPES.equals(ns)&&"Types".equals(local):
                        worksheet?SPREADSHEET.equals(ns)&&"worksheet".equals(local):
                        part.equals("xl/workbook.xml")?SPREADSHEET.equals(ns)&&"workbook".equals(local):
                        part.equals("xl/sharedStrings.xml")?SPREADSHEET.equals(ns)&&"sst".equals(local):
                        part.equals("xl/styles.xml")?SPREADSHEET.equals(ns)&&"styleSheet".equals(local):true;
                    if(!valid)throw fail(Code.XLSX_INVALID_LAYOUT);
                }
                if(REL.equals(ns)&&"Relationship".equals(local)){
                    String mode=reader.getAttributeValue(null,"TargetMode");
                    String target=reader.getAttributeValue(null,"Target"),type=reader.getAttributeValue(null,"Type");
                    if((mode!=null&&!"Internal".equals(mode))||target==null||type==null||!REL_TYPES.contains(type)
                            ||target.contains("..")||target.contains("\\")||target.contains(":")
                            ||target.contains("%")||target.contains("?")||target.contains("#")
                            ||target.startsWith("//"))
                        throw fail(Code.XLSX_UNSAFE_CONTENT);
                    String id=reader.getAttributeValue(null,"Id");
                    if(id==null||!names.add(id)||!validTarget(part,type,target))
                        throw fail(Code.XLSX_UNSAFE_CONTENT);
                }
                if(TYPES.equals(ns)&&("Override".equals(local)||"Default".equals(local))){
                    String type=reader.getAttributeValue(null,"ContentType");
                    // LibreOffice 26.2 WriteContentTypes unconditionally exports
                    // PNG/JPEG/fntdata defaults even without such parts. Only the
                    // exact unused metadata pairs are admitted, not binary parts,
                    // overrides or relationships to them.
                    String extension=reader.getAttributeValue(null,"Extension");
                    boolean unusedMediaDefault=part.equals("[Content_Types].xml")&&depth==2
                        &&"Default".equals(local)&&reader.getAttributeCount()==2
                        &&(("image/png".equals(type)&&"png".equals(extension))
                        ||("image/jpeg".equals(type)&&"jpeg".equals(extension))
                        ||("application/x-fontdata".equals(type)&&"fntdata".equals(extension)));
                    if(type==null||(!CONTENT_TYPES.contains(type)&&!unusedMediaDefault))
                        throw fail(Code.XLSX_UNSAFE_CONTENT);
                }
                if(SPREADSHEET.equals(ns)){
                    if("definedName".equals(local)){
                        String name=reader.getAttributeValue(null,"name");
                        String value=reader.getElementText();depth--;
                        if(name==null||!names.add(name)||!validDefinedName(name,value))
                            throw fail(Code.XLSX_UNSAFE_CONTENT);
                        continue;
                    }
                    if("extLst".equals(local)){
                        if(!part.equals("xl/workbook.xml")||depth!=2)throw fail(Code.XLSX_UNSAFE_CONTENT);
                        inspectCalcExtension(reader,budget);depth--;continue;
                    }
                    if("dataValidation".equals(local)){
                        if(!worksheet||validationDepth!=0||!"list".equals(reader.getAttributeValue(null,"type"))
                            ||!validValidationRange(reader.getAttributeValue(null,"sqref")))
                            throw fail(Code.XLSX_UNSAFE_CONTENT);
                        validationDepth=depth;validationFormula1=false;validationFormula2=false;
                    }
                    if("formula1".equals(local)){
                        if(validationDepth!=depth-1||validationFormula1)throw fail(Code.XLSX_UNSAFE_CONTENT);
                        validationFormula1=true;
                        String value=reader.getElementText();depth--;
                        if(!"RM_GROUP_CODES".equals(value))throw fail(Code.XLSX_UNSAFE_CONTENT);
                        continue;
                    }
                    if("formula2".equals(local)){
                        if(validationDepth!=depth-1||!validationFormula1||validationFormula2)
                            throw fail(Code.XLSX_UNSAFE_CONTENT);
                        validationFormula2=true;
                        String value=reader.getElementText();depth--;
                        // Calc's unused second constant for list validation.
                        if(!"0".equals(value))throw fail(Code.XLSX_UNSAFE_CONTENT);
                        continue;
                    }
                    if("formula".equals(local)||"conditionalFormatting".equals(local))
                        throw fail(Code.XLSX_UNSAFE_CONTENT);
                    if(Set.of("f","externalReference","externalReferences","oleObject","oleObjects",
                            "drawing","legacyDrawing","hyperlink","hyperlinks","extLst").contains(local))
                        throw fail(Code.XLSX_UNSAFE_CONTENT);
                    if(("c".equals(local)||"si".equals(local))&&++budget.cellsStrings>MAX_CELLS_STRINGS)
                        throw fail(Code.XLSX_LIMIT_EXCEEDED);
                    if("row".equals(local)){
                        String ref=reader.getAttributeValue(null,"r");
                        if(ref==null||!ref.matches("[1-9][0-9]{0,3}")||Integer.parseInt(ref)>MAX_ROWS+2)
                            throw fail(Code.XLSX_LIMIT_EXCEEDED);
                        if(worksheet){
                            int row=Integer.parseInt(ref);
                            if(currentRow!=0||row<=lastRow)throw fail(Code.XLSX_INVALID_LAYOUT);
                            currentRow=row;lastRow=row;lastColumn=0;
                        }
                    }
                    if("c".equals(local)){
                        String ref=reader.getAttributeValue(null,"r");
                        if(ref==null||!ref.matches("[A-Z]{1,2}[1-9][0-9]{0,3}"))
                            throw fail(Code.XLSX_INVALID_LAYOUT);
                        int col=0,i=0;
                        while(i<ref.length()&&Character.isUpperCase(ref.charAt(i)))
                            col=col*26+(ref.charAt(i++)-'A'+1);
                        int row=Integer.parseInt(ref.substring(i));
                        if(col>MAX_COLUMNS||row>MAX_ROWS+2)throw fail(Code.XLSX_LIMIT_EXCEEDED);
                        if(worksheet){
                            if(currentRow!=row||col<=lastColumn)throw fail(Code.XLSX_INVALID_LAYOUT);
                            lastColumn=col;
                        }
                    }
                }
            }
        }finally{reader.close();}
    }
    private static final class Budget {int elements,cellsStrings;}
    private static WorkbookRejected fail(Code code){return new WorkbookRejected(code);}

    private static boolean validTarget(String part,String type,String target){
        // Only the two supported relationship owners may reference package parts.
        String path=target.startsWith("/")?target.substring(1):
            part.equals("xl/_rels/workbook.xml.rels")?"xl/"+target:target;
        if(!allowed(path))return false;
        if(part.equals("_rels/.rels")){
            return (type.equals(OFFICE_REL+"officeDocument")&&path.equals("xl/workbook.xml"))
                ||((type.equals(REL+"/metadata/core-properties")||type.equals(OFFICE_REL+"metadata/core-properties"))&&path.equals("docProps/core.xml"))
                ||(type.equals(OFFICE_REL+"extended-properties")&&path.equals("docProps/app.xml"))
                ||(type.equals(OFFICE_REL+"custom-properties")&&path.equals("docProps/custom.xml"));
        }
        if(!part.equals("xl/_rels/workbook.xml.rels"))return false;
        return (type.equals(OFFICE_REL+"worksheet")&&path.matches("xl/worksheets/sheet[1-9][0-9]{0,2}\\.xml"))
            ||(type.equals(OFFICE_REL+"styles")&&path.equals("xl/styles.xml"))
            ||(type.equals(OFFICE_REL+"sharedStrings")&&path.equals("xl/sharedStrings.xml"))
            ||(type.equals(OFFICE_REL+"theme")&&path.matches("xl/theme/theme[1-9][0-9]{0,2}\\.xml"));
    }
    private static boolean validDefinedName(String name,String value){
        if("RM_GROUP_CODES".equals(name)){
            if(value.matches("'?RM_DICT'?!\\$A\\$2"))return true;
            return value.matches("'?RM_DICT'?!\\$A\\$2:\\$A\\$[1-9][0-9]{0,3}")
                &&Integer.parseInt(value.substring(value.lastIndexOf('$')+1))<=MAX_ROWS+1;
        }
        if("_xlnm._FilterDatabase".equals(name))
            return value.matches("'?RM_DATA'?!\\$A\\$[12]:\\$F\\$[1-9][0-9]{0,3}")
                &&Integer.parseInt(value.substring(value.lastIndexOf('$')+1))<=MAX_ROWS+2;
        return false;
    }


    private static boolean validValidationRange(String range){
        if(range==null||!range.matches("D[1-9][0-9]{0,3}(:D[1-9][0-9]{0,3})?"))return false;
        String[] cells=range.split(":");
        int start=Integer.parseInt(cells[0].substring(1));
        int end=Integer.parseInt(cells[cells.length-1].substring(1));
        return start>=3&&end>=start&&end<=MAX_ROWS+2;
    }
    /** Admit only the two observed inert LibreOffice calculation syntax flags.
     * No arbitrary extensions, nested markup, formulas or external references. */
    private static void inspectCalcExtension(XMLStreamReader reader,Budget budget)throws XMLStreamException{
        if(reader.getAttributeCount()!=0)throw fail(Code.XLSX_UNSAFE_CONTENT);
        int phase=0;
        while(reader.hasNext()){
            int e=reader.next();
            if(e==XMLStreamConstants.CHARACTERS||e==XMLStreamConstants.SPACE){
                if(!reader.isWhiteSpace())throw fail(Code.XLSX_UNSAFE_CONTENT);
                continue;
            }
            String name=(e==XMLStreamConstants.START_ELEMENT||e==XMLStreamConstants.END_ELEMENT)?reader.getLocalName():"";
            String ns=(e==XMLStreamConstants.START_ELEMENT||e==XMLStreamConstants.END_ELEMENT)?reader.getNamespaceURI():"";
            if(e==XMLStreamConstants.START_ELEMENT&&++budget.elements>MAX_ELEMENTS)throw fail(Code.XLSX_LIMIT_EXCEEDED);
            if(phase==0&&e==XMLStreamConstants.START_ELEMENT&&SPREADSHEET.equals(ns)&&"ext".equals(name)
                    &&reader.getAttributeCount()==1&&"{7626C862-2A13-11E5-B345-FEFF819CDC9F}".equals(reader.getAttributeValue(null,"uri")))phase=1;
            else if(phase==1&&e==XMLStreamConstants.START_ELEMENT&&"http://schemas.libreoffice.org/".equals(ns)&&"extCalcPr".equals(name)
                    &&reader.getAttributeCount()==1
                    &&("ExcelA1".equals(reader.getAttributeValue(null,"stringRefSyntax"))
                        ||"CalcA1ExcelA1".equals(reader.getAttributeValue(null,"stringRefSyntax"))))phase=2;
            else if(phase==2&&e==XMLStreamConstants.END_ELEMENT&&"http://schemas.libreoffice.org/".equals(ns)&&"extCalcPr".equals(name))phase=3;
            else if(phase==3&&e==XMLStreamConstants.END_ELEMENT&&SPREADSHEET.equals(ns)&&"ext".equals(name))phase=4;
            else if(phase==4&&e==XMLStreamConstants.END_ELEMENT&&SPREADSHEET.equals(ns)&&"extLst".equals(name))return;
            else throw fail(Code.XLSX_UNSAFE_CONTENT);
        }
        throw fail(Code.XLSX_INVALID_FORMAT);
    }

}
