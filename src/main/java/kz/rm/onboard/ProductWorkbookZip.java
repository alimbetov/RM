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
        REL+"/metadata/core-properties");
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
                inspect(xml,budget);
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
    private static void inspect(byte[] xml,Budget budget)throws XMLStreamException{
        XMLInputFactory factory=XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD,false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES,false);
        factory.setXMLResolver((publicId,systemId,base,namespace)->{throw new XMLStreamException("External entity denied");});
        XMLStreamReader reader=factory.createXMLStreamReader(new ByteArrayInputStream(xml));
        int depth=0;
        try{
            while(reader.hasNext()){
                int event=reader.next();
                if(event==XMLStreamConstants.DTD||event==XMLStreamConstants.ENTITY_REFERENCE)
                    throw fail(Code.XLSX_UNSAFE_CONTENT);
                if(event==XMLStreamConstants.END_ELEMENT){depth--;continue;}
                if(event!=XMLStreamConstants.START_ELEMENT)continue;
                if(++depth>64||++budget.elements>MAX_ELEMENTS||reader.getAttributeCount()>64)
                    throw fail(Code.XLSX_LIMIT_EXCEEDED);
                String local=reader.getLocalName(),ns=reader.getNamespaceURI();
                if(REL.equals(ns)&&"Relationship".equals(local)){
                    String mode=reader.getAttributeValue(null,"TargetMode");
                    String target=reader.getAttributeValue(null,"Target"),type=reader.getAttributeValue(null,"Type");
                    if((mode!=null&&!"Internal".equals(mode))||target==null||type==null||!REL_TYPES.contains(type)
                            ||target.contains("..")||target.contains("\\")||target.contains(":")
                            ||target.contains("%")||target.contains("?")||target.contains("#")
                            ||target.startsWith("//"))
                        throw fail(Code.XLSX_UNSAFE_CONTENT);
                }
                if(TYPES.equals(ns)&&("Override".equals(local)||"Default".equals(local))){
                    String type=reader.getAttributeValue(null,"ContentType");
                    if(type==null||!CONTENT_TYPES.contains(type))throw fail(Code.XLSX_UNSAFE_CONTENT);
                }
                if(SPREADSHEET.equals(ns)){
                    if(Set.of("f","externalReference","externalReferences","oleObject","oleObjects",
                            "drawing","legacyDrawing","hyperlink","hyperlinks","extLst").contains(local))
                        throw fail(Code.XLSX_UNSAFE_CONTENT);
                    if(("c".equals(local)||"si".equals(local))&&++budget.cellsStrings>MAX_CELLS_STRINGS)
                        throw fail(Code.XLSX_LIMIT_EXCEEDED);
                    if("row".equals(local)){
                        String ref=reader.getAttributeValue(null,"r");
                        if(ref!=null&&(!ref.matches("[1-9][0-9]{0,3}")||Integer.parseInt(ref)>MAX_ROWS+2))
                            throw fail(Code.XLSX_LIMIT_EXCEEDED);
                    }
                    if("c".equals(local)){
                        String ref=reader.getAttributeValue(null,"r");
                        if(ref==null||!ref.matches("[A-Z]{1,2}[1-9][0-9]{0,3}"))
                            throw fail(Code.XLSX_INVALID_LAYOUT);
                        int col=0,i=0;
                        while(i<ref.length()&&Character.isUpperCase(ref.charAt(i)))
                            col=col*26+(ref.charAt(i++)-'A'+1);
                        if(col>MAX_COLUMNS||Integer.parseInt(ref.substring(i))>MAX_ROWS+2)
                            throw fail(Code.XLSX_LIMIT_EXCEEDED);
                    }
                }
            }
        }finally{reader.close();}
    }
    private static final class Budget {int elements,cellsStrings;}
    private static WorkbookRejected fail(Code code){return new WorkbookRejected(code);}
}
