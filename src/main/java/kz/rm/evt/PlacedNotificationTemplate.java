package kz.rm.evt;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * IE-06 pure PLACED notification template primitive.
 * Inspired by Collectra PlaceholderGrammar, TemplateCompiler and TemplateRenderer.
 * No arbitrary expression, HTML, payload map, IO or enqueue. Package-private:
 * callers must establish tenant, source and recipient admission separately.
 * Rendered text is plain text, never trusted HTML.
 */
final class PlacedNotificationTemplate {
    static final int MAX_TEMPLATE_BYTES = 4096;
    static final int MAX_PLACEHOLDERS = 32;
    static final int MAX_OUTPUT_BYTES = 8192;

    private enum Field { ORDER_ID, ORDER_STATUS, MOVEMENT_WAREHOUSE, MOVEMENT_ITEM, MOVEMENT_DIRECTION, MOVEMENT_POSTING_VERSION }
    private sealed interface Token permits Literal, Placeholder {}
    private record Literal(String value) implements Token {}
    private record Placeholder(Field field) implements Token {}

    record Preview(UUID templateId, long revision, String plainText) {}

    private final UUID templateId;
    private final long revision;
    private final List<Token> tokens;

    private PlacedNotificationTemplate(UUID templateId, long revision, List<Token> tokens) {
        this.templateId = templateId;
        this.revision = revision;
        this.tokens = List.copyOf(tokens);
    }

    static PlacedNotificationTemplate compile(UUID templateId,long revision,String body){return compile(templateId,revision,body,false);}
    static PlacedNotificationTemplate compile(UUID templateId, long revision, String body,boolean inventory) {
        Objects.requireNonNull(templateId, "templateId");
        if (revision < 1) throw new IllegalArgumentException("EVT_TEMPLATE_REVISION");
        if (body == null || body.isBlank() || body.length() > MAX_TEMPLATE_BYTES
                || bytes(body) > MAX_TEMPLATE_BYTES)
            throw new IllegalArgumentException("EVT_TEMPLATE_SIZE");
        if (body.codePoints().anyMatch(PlacedNotificationTemplate::unsafeCodePoint))
            throw new IllegalArgumentException("EVT_TEMPLATE_UNSAFE_TEXT");

        List<Token> tokens = new ArrayList<>();
        int cursor = 0;
        int placeholders = 0;
        while (cursor < body.length()) {
            char ch = body.charAt(cursor);
            if (ch == '}') throw new IllegalArgumentException("EVT_TEMPLATE_SYNTAX");
            if (ch == '{') {
                if (!body.startsWith("{{", cursor))
                    throw new IllegalArgumentException("EVT_TEMPLATE_SYNTAX");
                int end = body.indexOf("}}", cursor + 2);
                if (end < 0) throw new IllegalArgumentException("EVT_TEMPLATE_SYNTAX");
                String key = body.substring(cursor + 2, end);
                Field field = switch (key) {
                    case "order.id" -> Field.ORDER_ID;
                    case "order.status" -> Field.ORDER_STATUS;
                    case "movement.warehouse_id" -> Field.MOVEMENT_WAREHOUSE;
                    case "movement.item_id" -> Field.MOVEMENT_ITEM;
                    case "movement.direction" -> Field.MOVEMENT_DIRECTION;
                    case "movement.posting_version" -> Field.MOVEMENT_POSTING_VERSION;
                    default -> throw new IllegalArgumentException("EVT_TEMPLATE_FIELD_DENIED");
                };
                if(inventory!=field.name().startsWith("MOVEMENT_"))throw new IllegalArgumentException("EVT_TEMPLATE_FIELD_DENIED");
                if (++placeholders > MAX_PLACEHOLDERS)
                    throw new IllegalArgumentException("EVT_TEMPLATE_PLACEHOLDER_LIMIT");
                tokens.add(new Placeholder(field));
                cursor = end + 2;
            } else {
                int start = cursor++;
                while (cursor < body.length() && body.charAt(cursor) != '{'
                        && body.charAt(cursor) != '}') cursor++;
                tokens.add(new Literal(body.substring(start, cursor)));
            }
        }
        return new PlacedNotificationTemplate(templateId, revision, tokens);
    }

    Preview preview(UUID orderId) {return preview(orderId,"PLACED");}
    Preview preview(UUID orderId,String eventStatus) {
        if(eventStatus==null||!java.util.Set.of("PLACED","CONFIRMED","COMPLETED","CANCELLED").contains(eventStatus))
            throw new IllegalArgumentException("EVT_TEMPLATE_STATUS");
        Objects.requireNonNull(orderId, "orderId");
        return render(orderId,eventStatus,null);
    }
    Preview previewMovement(TypedEventCondition.MovementFacts movement){return render(null,null,Objects.requireNonNull(movement));}
    private Preview render(UUID orderId,String eventStatus,TypedEventCondition.MovementFacts movement){
        StringBuilder out = new StringBuilder();
        for (Token token : tokens) {
            switch (token) {
                case Literal literal -> out.append(literal.value());
                case Placeholder placeholder -> out.append(switch (placeholder.field()) {
                    case ORDER_ID -> orderId.toString();
                    case ORDER_STATUS -> eventStatus;
                    case MOVEMENT_WAREHOUSE -> movement.warehouse().toString();
                    case MOVEMENT_ITEM -> movement.item().toString();
                    case MOVEMENT_DIRECTION -> movement.direction();
                    case MOVEMENT_POSTING_VERSION -> Long.toString(movement.postingVersion());
                });
            }
        }
        String rendered = out.toString();
        if (bytes(rendered) > MAX_OUTPUT_BYTES)
            throw new IllegalArgumentException("EVT_TEMPLATE_OUTPUT_LIMIT");
        return new Preview(templateId, revision, rendered);
    }

    private static int bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8).length;
    }

    private static boolean unsafeCodePoint(int cp) {
        return cp == '<' || cp == '>' || cp == '&'
                || (Character.isISOControl(cp) && cp != '\n' && cp != '\t')
                || Character.getType(cp) == Character.FORMAT
                || Character.getType(cp) == Character.SURROGATE;
    }
}
