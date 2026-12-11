package io.github.baevkir.sessionbot.internal;

import io.github.baevkir.sessionbot.annotation.BotCommand;
import io.github.baevkir.sessionbot.annotation.CommandMethod;
import io.github.baevkir.sessionbot.annotation.OnCallback;
import io.github.baevkir.sessionbot.annotation.Parameter;
import io.github.baevkir.sessionbot.annotation.Rendering;
import io.github.baevkir.sessionbot.fixtures.FixtureCommandConfig;
import io.github.baevkir.sessionbot.fixtures.OpenBoard;
import io.github.baevkir.sessionbot.fixtures.OrderCommand.Delivery;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.telegram.telegrambots.meta.api.objects.User;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RecordChecksTest {

    private AnnotationConfigApplicationContext context;

    @BeforeEach
    void setUp() {
        context = new AnnotationConfigApplicationContext();
        context.register(FixtureCommandConfig.class);
        context.refresh();
    }

    @AfterEach
    void tearDown() {
        context.close();
    }

    @Test
    void aComponentNameTakenTwiceFails() {
        assertFails(new NameTwice(), "Command 'twice', method go", "street");
    }

    @Test
    void anOptionalPrimitiveComponentFails() {
        assertFails(new OptionalPrimitive(), "Command 'tally', method tally", "count", "primitive", "use Integer");
    }

    @Test
    void aGenericRecordFails() {
        assertFails(new Generic(), "Command 'boxes', method put", "Box", "generic");
    }

    @Test
    void anInjectedTypeComponentFails() {
        assertFails(new Injected(), "Command 'notes', method note", "from", "User");
    }

    @Test
    void aNestedRecordComponentWithoutParameterFails() {
        assertFails(new Nested(), "Command 'nested', method ship", "parcel", "Parcel", "not expanded");
    }

    @Test
    void aNestedRecordComponentWithParameterPasses() {
        assertThatCode(() -> new CommandsDispatcher(new NestedValue(), context)).doesNotThrowAnyException();
    }

    @Test
    void anActionHandlersRecordIsChecked() throws Exception {
        var method = BoxActions.class.getMethod("open", OpenBoard.class, Box.class);
        assertThatThrownBy(() -> CommandsDispatcher.forAction(new BoxActions(), method, ActionType.of(OpenBoard.class),
            context, true))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContainingAll("Command 'sb', method open", "Box", "generic");
    }

    @Test
    void twoRecordsWithDistinctNamesPass() {
        assertThatCode(() -> new CommandsDispatcher(new TwoRecords(), context)).doesNotThrowAnyException();
    }

    @Test
    void aComponentsOptionsMistakeFails() {
        assertFails(new NoOptions(), "'choice'", "accepts only options but has none");
    }

    private void assertFails(Object command, String... fragments) {
        assertThatThrownBy(() -> new CommandsDispatcher(command, context))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContainingAll(fragments);
    }

    @BotCommand("twice")
    public static class NameTwice {
        @CommandMethod(arguments = "go&{street}&{house}")
        public void go(@Parameter("street") String street, Delivery delivery) {
        }
    }

    @BotCommand("tally")
    public static class OptionalPrimitive {
        @CommandMethod(arguments = "tally&{count}")
        public void tally(Count count) {
        }
    }

    @BotCommand("boxes")
    public static class Generic {
        @CommandMethod(arguments = "put&{value}")
        public void put(Box<String> box) {
        }
    }

    @BotCommand("notes")
    public static class Injected {
        @CommandMethod(arguments = "note&{text}&{from}")
        public void note(Note note) {
        }
    }

    @BotCommand("place")
    public static class TwoRecords {
        @CommandMethod(arguments = "place&{street}&{house}")
        public void place(Street street, House house) {
        }
    }

    @BotCommand("pick")
    public static class NoOptions {
        @CommandMethod(arguments = "pick&{choice}")
        public void pick(Pick pick) {
        }
    }

    @BotCommand("nested")
    public static class Nested {
        @CommandMethod(arguments = "ship&{name}&{parcel}")
        public void ship(Shipment shipment) {
        }
    }

    @BotCommand("valued")
    public static class NestedValue {
        @CommandMethod(arguments = "ship&{name}&{parcel}")
        public void ship(LabelledShipment shipment) {
        }
    }

    public static class BoxActions {
        @OnCallback
        public void open(OpenBoard action, Box<String> box) {
        }
    }

    public record Parcel(String code) {
    }

    public record Shipment(String name, Parcel parcel) {
    }

    public record LabelledShipment(String name, @Parameter("parcel") Parcel parcel) {
    }

    public record Count(@Parameter(required = false) int count) {
    }

    public record Box<T>(T value) {
    }

    public record Note(String text, User from) {
    }

    public record Street(String street) {
    }

    public record House(Long house) {
    }

    public record Pick(@Parameter(rendering = @Rendering(onlyOptions = true)) String choice) {
    }
}
