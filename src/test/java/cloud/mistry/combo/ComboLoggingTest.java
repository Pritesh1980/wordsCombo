package cloud.mistry.combo;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What Combo writes to the log. Production logs at INFO, so anything logged per lookup at INFO or above
 * adds a line to the log for every request.
 */
class ComboLoggingTest
{
    private static final String COMBO_LOGGER = Combo.class.getName();

    private final List<LogEvent> events = new CopyOnWriteArrayList<>();
    private final AbstractAppender capture = new AbstractAppender("capture", null, null, true, Property.EMPTY_ARRAY)
    {
        @Override
        public void append(LogEvent event)
        {
            events.add(event.toImmutable());
        }
    };
    private LoggerContext context;
    private LoggerConfig previousConfig;

    @BeforeEach
    void captureEverythingComboLogs()
    {
        context = (LoggerContext) LogManager.getContext(false);
        Configuration config = context.getConfiguration();
        // addLogger won't replace a config the log4j2 file already gives this logger, so swap it out by hand.
        previousConfig = config.getLoggers().get(COMBO_LOGGER);
        config.removeLogger(COMBO_LOGGER);

        capture.start();
        LoggerConfig comboLogs = new LoggerConfig(COMBO_LOGGER, Level.ALL, false);
        comboLogs.addAppender(capture, Level.ALL, null);
        config.addLogger(COMBO_LOGGER, comboLogs);
        context.updateLoggers();
    }

    @AfterEach
    void stopCapturing()
    {
        Configuration config = context.getConfiguration();
        config.removeLogger(COMBO_LOGGER);
        if( previousConfig != null )
        {
            config.addLogger(COMBO_LOGGER, previousConfig);
        }
        context.updateLoggers();
        capture.stop();
    }

    private List<String> messagesAtInfoOrAbove()
    {
        return events.stream()
                     .filter(event -> event.getLevel().isMoreSpecificThan(Level.INFO))
                     .map(event -> event.getLevel() + " " + event.getMessage().getFormattedMessage())
                     .toList();
    }

    @Test
    void lookupsLogNothingAtInfoOrAbove()
    {
        Combo combo = new Combo(Path.of("words"));
        events.clear();

        combo.lookupWord("hammer");
        combo.lookupNumber("813358");

        assertEquals(List.of(), messagesAtInfoOrAbove());
    }

    @Test
    void loadingTheDictionaryLogsOneInfoLineWithTheCounts()
    {
        new Combo(Path.of("words"));

        List<String> logged = messagesAtInfoOrAbove();
        assertEquals(1, logged.size(), logged::toString);
        assertTrue(logged.get(0).startsWith("INFO "), logged::toString);
        assertTrue(logged.get(0).contains("17462 words"), logged::toString);
        assertTrue(logged.get(0).contains("13947 numbers"), logged::toString);
        assertTrue(logged.get(0).contains("12654 of them ranked"), logged::toString);
    }

    @Test
    void missingFrequencyListLogsAnErrorAndStillLoadsTheDictionary()
    {
        new Combo(Path.of("words"), null);

        List<String> logged = messagesAtInfoOrAbove();
        assertEquals(2, logged.size(), logged::toString);
        assertTrue(logged.get(0).startsWith("ERROR "), logged::toString);
        assertTrue(logged.get(0).contains("word frequency list"), logged::toString);
        assertTrue(logged.get(1).startsWith("INFO "), logged::toString);
        assertTrue(logged.get(1).contains("17462 words"), logged::toString);
        assertTrue(logged.get(1).contains("0 of them ranked"), logged::toString);
    }
}
