package kz.rm.evt;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.Objects;
import static kz.rm.evt.EventFieldCatalog.*;

/** Bounded prefix grammar v2: AND/OR (binary), NOT (unary), op field literal.
 * MONEY adds a required ISO-shaped currency token. Unknown currency mismatch
 * is never converted into a positive match by NOT. No IO or dynamic code.
 */
final class TypedEventCondition {
    enum Truth { TRUE,FALSE,UNKNOWN;
        Truth not(){return this==TRUE?FALSE:this==FALSE?TRUE:UNKNOWN;}
        Truth and(Truth b){return this==FALSE||b==FALSE?FALSE:this==TRUE&&b==TRUE?TRUE:UNKNOWN;}
        Truth or(Truth b){return this==TRUE||b==TRUE?TRUE:this==FALSE&&b==FALSE?FALSE:UNKNOWN;}
    }
    record Facts(UUID orderId,BigDecimal bookedTotal,String currency,long lineCount,String status){
        Facts(UUID orderId,BigDecimal bookedTotal,String currency,long lineCount){this(orderId,bookedTotal,currency,lineCount,"PLACED");}
        Facts{
            Objects.requireNonNull(orderId);Objects.requireNonNull(bookedTotal);Objects.requireNonNull(currency);
            if(status==null||!java.util.Set.of("PLACED","CONFIRMED","COMPLETED","CANCELLED").contains(status)||bookedTotal.signum()<0||!currency.matches("[A-Z]{3}")||lineCount<1)
                throw new IllegalArgumentException("EVT_SOURCE_FIELDS_INVALID");
        }
    }
    private interface Node{Truth eval(Facts facts);}
    private record Binary(boolean and,Node a,Node b) implements Node{
        public Truth eval(Facts f){return and?a.eval(f).and(b.eval(f)):a.eval(f).or(b.eval(f));}
    }
    private record Not(Node value) implements Node{public Truth eval(Facts f){return value.eval(f).not();}}
    private record Compare(Operator op,Field field,Object literal,String currency) implements Node{
        public Truth eval(Facts f){
            int c=switch(field){
                case ORDER_ID -> f.orderId().compareTo((UUID)literal);
                case ORDER_STATUS -> f.status().compareTo((String)literal);
                case BOOKED_CURRENCY -> f.currency().compareTo((String)literal);
                case BOOKED_LINE_COUNT -> Long.compare(f.lineCount(),(Long)literal);
                case BOOKED_TOTAL -> f.bookedTotal().compareTo((BigDecimal)literal);
            };
            if(field==Field.BOOKED_TOTAL&&!f.currency().equals(currency))return Truth.UNKNOWN;
            boolean matches=switch(op){case EQ->c==0;case NE->c!=0;case GT->c>0;case GE->c>=0;case LT->c<0;case LE->c<=0;};
            return matches?Truth.TRUE:Truth.FALSE;
        }
    }
    private final Node root;
    private final java.util.Set<String> currencies;
    private TypedEventCondition(Node root,java.util.Set<String> currencies){this.root=root;this.currencies=java.util.Set.copyOf(currencies);}
    java.util.Set<String> currencyLiterals(){return currencies;}
    static TypedEventCondition compile(String expression){
        if(expression==null||expression.length()>4096||!expression.matches("[A-Za-z0-9_. -]+"))
            throw new IllegalArgumentException("EVT_CONDITION_SYNTAX");
        var parser=new Parser(expression.split(" ",-1));
        var root=parser.parse(1);
        if(parser.pos!=parser.tokens.length)throw new IllegalArgumentException("EVT_CONDITION_TRAILING");
        return new TypedEventCondition(root,parser.currencies);
    }
    Truth evaluate(Facts facts){return facts==null?Truth.UNKNOWN:root.eval(facts);}
    private static final class Parser{
        final String[] tokens;int pos,nodes;
        final java.util.Set<String> currencies=new java.util.HashSet<>();
        Parser(String[] tokens){this.tokens=tokens;if(tokens.length>256)throw new IllegalArgumentException("EVT_CONDITION_LIMIT");}
        String next(){if(pos>=tokens.length||tokens[pos].isEmpty())throw new IllegalArgumentException("EVT_CONDITION_SYNTAX");return tokens[pos++];}
        Node parse(int depth){
            if(depth>8||++nodes>63)throw new IllegalArgumentException("EVT_CONDITION_LIMIT");
            String token=next();
            if(token.equals("AND")||token.equals("OR"))return new Binary(token.equals("AND"),parse(depth+1),parse(depth+1));
            if(token.equals("NOT"))return new Not(parse(depth+1));
            Operator op=Operator.valueOf(token);Field field=Field.require(next());
            if(!field.operators().contains(op))throw new IllegalArgumentException("EVT_OPERATOR_TYPE");
            String raw=next();Object value;String currency=null;
            switch(field.type()){
                case UUID -> {UUID id=UUID.fromString(raw);if(!id.toString().equals(raw))throw new IllegalArgumentException("EVT_UUID_LITERAL");value=id;}
                case TEXT -> {
                    if(field==Field.ORDER_STATUS&&!raw.matches("[A-Z_]{1,32}"))throw new IllegalArgumentException("EVT_STATUS_LITERAL");
                    if(field==Field.BOOKED_CURRENCY&&!raw.matches("[A-Z]{3}"))throw new IllegalArgumentException("EVT_CURRENCY_LITERAL");
                    value=raw;
                }
                case INTEGER -> {if(!raw.matches("[0-9]{1,12}"))throw new IllegalArgumentException("EVT_INTEGER_LITERAL");value=Long.parseLong(raw);}
                case MONEY -> {
                    if(!raw.matches("[0-9]{1,18}(\\.[0-9]{1,6})?"))throw new IllegalArgumentException("EVT_MONEY_LITERAL");
                    value=new BigDecimal(raw);currency=next();
                    if(!currency.matches("[A-Z]{3}"))throw new IllegalArgumentException("EVT_CURRENCY_LITERAL");
                }
                default -> throw new IllegalArgumentException("EVT_FIELD_TYPE");
            }
            if(field==Field.BOOKED_CURRENCY)currencies.add(raw);
            if(currency!=null)currencies.add(currency);
            return new Compare(op,field,value,currency);
        }
    }
}
