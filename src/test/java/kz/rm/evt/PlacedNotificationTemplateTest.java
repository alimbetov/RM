package kz.rm.evt;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PlacedNotificationTemplateTest {
    private static final UUID TEMPLATE = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID ORDER = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Test void immutableRevisionAndTypedPreview() {
        var compiled = PlacedNotificationTemplate.compile(TEMPLATE, 1,
                "Заказ {{order.id}}: {{order.status}}");
        var preview = compiled.preview(ORDER);
        assertThat(preview.templateId()).isEqualTo(TEMPLATE);
        assertThat(preview.revision()).isEqualTo(1);
        assertThat(preview.plainText()).isEqualTo("Заказ " + ORDER + ": PLACED");
        assertThat(compiled.preview(ORDER)).isEqualTo(preview);
        var newer = PlacedNotificationTemplate.compile(TEMPLATE, 2, "New {{order.status}}");
        assertThat(newer.preview(ORDER).revision()).isEqualTo(2);
        assertThat(compiled.preview(ORDER)).isEqualTo(preview);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{{buyer.email}}", "{{tenant.secret}}", "{{pickup.token}}",
            "{{order.id.toString()}}", "{{order.id + 1}}", "{{ order.id }}",
            "{{order.id", "{order.id}", "order}}", "{{{order.id}}}", "<b>order</b>",
            "&lt;script&gt;", "bad\u202Etext", "bad\u0000text"})
    void rejectsUnapprovedFieldsExpressionsAndUnsafeText(String template) {
        assertThatThrownBy(() -> PlacedNotificationTemplate.compile(TEMPLATE, 1, template))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test void boundsRevisionBytesAndTokenCount() {
        assertThatThrownBy(() -> PlacedNotificationTemplate.compile(TEMPLATE, 0, "order"))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("EVT_TEMPLATE_REVISION");
        assertThatThrownBy(() -> PlacedNotificationTemplate.compile(TEMPLATE, 1, "я".repeat(2049)))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("EVT_TEMPLATE_SIZE");
        assertThatThrownBy(() -> PlacedNotificationTemplate.compile(TEMPLATE, 1,
                "{{order.id}}".repeat(33)))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("EVT_TEMPLATE_PLACEHOLDER_LIMIT");
        assertThatThrownBy(() -> PlacedNotificationTemplate.compile(TEMPLATE, 1, " "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PlacedNotificationTemplate.compile(TEMPLATE, 1, "order").preview(null))
                .isInstanceOf(NullPointerException.class);
        assertThat(PlacedNotificationTemplate.compile(TEMPLATE, 1, "Тапсырыс\n{{order.status}}")
                .preview(ORDER).plainText()).isEqualTo("Тапсырыс\nPLACED");
    }
}
