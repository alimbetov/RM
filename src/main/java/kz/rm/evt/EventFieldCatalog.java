package kz.rm.evt;

import kz.rm.intelligence.CanonicalFactKey;
import java.util.List;
import java.util.Set;

/** Closed owner-defined catalog, adapted from Collectra FieldCatalogService.
 * No tenant-defined fields, arbitrary paths, query expressions or source payloads.
 * SALES ruleSupported means draft/preview only; delivery remains PLACED-only.
 */
public final class EventFieldCatalog {
    private EventFieldCatalog(){}
    public enum Type { UUID, TEXT, INTEGER, MONEY }
    public enum Operator { EQ, NE, GT, GE, LT, LE }
    public enum Field {
        ORDER_ID("order.id",Type.UUID),
        ORDER_STATUS("order.status",Type.TEXT),
        BOOKED_CURRENCY("order.booked_currency",Type.TEXT),
        BOOKED_LINE_COUNT("order.booked_line_count",Type.INTEGER),
        BOOKED_TOTAL("order.booked_total",Type.MONEY),
        MOVEMENT_WAREHOUSE("movement.warehouse_id",Type.UUID), MOVEMENT_ITEM("movement.item_id",Type.UUID),
        MOVEMENT_DIRECTION("movement.direction",Type.TEXT), MOVEMENT_POSTING_VERSION("movement.posting_version",Type.INTEGER);
        private final String key;
        private final Type type;
        Field(String key,Type type){this.key=key;this.type=type;}
        public String key(){return key;}
        public Type type(){return type;}
        public Set<Operator> operators(){
            return type==Type.UUID || type==Type.TEXT ? Set.of(Operator.EQ,Operator.NE):Set.of(Operator.values());
        }
        static Field require(String key){
            for(Field f:values())if(f.key.equals(key))return f;
            throw new IllegalArgumentException("EVT_FIELD_DENIED");
        }
    }
    public record Event(CanonicalFactKey.Owner owner,CanonicalFactKey.Kind kind,
                        int schemaVersion,boolean ruleSupported,List<Field> fields){}
    static boolean inventory(CanonicalFactKey.Kind kind){return kind==CanonicalFactKey.Kind.STOCK_MOVEMENT;}
    static boolean accepts(CanonicalFactKey.Kind kind,Field field){return inventory(kind)==field.key().startsWith("movement.");}
    public static List<Event> events(){
        return java.util.Arrays.stream(CanonicalFactKey.Kind.values()).map(kind->{
            boolean supported=true;
            return new Event(kind==CanonicalFactKey.Kind.STOCK_MOVEMENT?CanonicalFactKey.Owner.INVENTORY:
                CanonicalFactKey.Owner.SALES,kind,supported?2:0,supported,java.util.Arrays.stream(Field.values()).filter(f->accepts(kind,f)).toList());
        }).toList();
    }
}
