package clinic.domain;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

public interface CalendarGateway {
    void export(List<CalendarEvent> events, Path destination) throws IOException;
}
