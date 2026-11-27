package com.wso.automation.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wso.automation.config.Settings;
import com.wso.automation.model.Records.Ticket;
import com.wso.automation.model.Records.OperationalSettings;
import jakarta.annotation.PreDestroy;
import java.sql.*;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;
import org.springframework.scheduling.annotation.Scheduled;

@Repository
@ConditionalOnProperty(name = "wso.mode", havingValue = "local")
public class LocalTicketStore implements TicketStore {
    private final ObjectMapper mapper;
    private final Connection connection;
    private final int retentionDays;

    public LocalTicketStore(Settings settings, ObjectMapper mapper) throws SQLException {
        this.mapper = mapper;
        this.retentionDays = settings.retentionDays();
        connection = DriverManager.getConnection(settings.localDatabase());
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE IF NOT EXISTS tickets (id VARCHAR(80) PRIMARY KEY, updated BIGINT NOT NULL, body CLOB NOT NULL)");
            statement.execute("CREATE INDEX IF NOT EXISTS tickets_updated ON tickets(updated)");
            statement.execute("CREATE TABLE IF NOT EXISTS app_configuration (name VARCHAR(40) PRIMARY KEY, body CLOB NOT NULL)");
            statement.execute("CREATE TABLE IF NOT EXISTS ticket_events (id VARCHAR(80), source_version BIGINT, received BIGINT NOT NULL, body CLOB NOT NULL, PRIMARY KEY(id, source_version))");
        }
    }

    @Override
    public synchronized <T> T update(String id, Function<Ticket, Change<T>> action) {
        Ticket current = find(id);
        long previousVersion = current == null ? -1 : current.work.version();
        Change<T> change = action.apply(current);
        if (change.save()) {
            Ticket next = change.ticket();
            try {
                connection.setAutoCommit(false);
                try (PreparedStatement statement = connection.prepareStatement("MERGE INTO tickets KEY(id) VALUES (?, ?, ?)")) {
                    statement.setString(1, id);
                    statement.setLong(2, next.updatedAt.toEpochMilli());
                    statement.setString(3, mapper.writeValueAsString(next));
                    statement.executeUpdate();
                }
                if (previousVersion != next.work.version()) {
                    try (PreparedStatement statement = connection.prepareStatement("INSERT INTO ticket_events VALUES (?, ?, ?, ?)")) {
                        statement.setString(1, id);
                        statement.setLong(2, next.work.version());
                        statement.setLong(3, next.receivedAt.toEpochMilli());
                        statement.setString(4, mapper.writeValueAsString(next.event));
                        statement.executeUpdate();
                    }
                }
                connection.commit();
            } catch (Exception exception) {
                try { connection.rollback(); } catch (SQLException rollback) { exception.addSuppressed(rollback); }
                throw new IllegalStateException("Could not persist automation record", exception);
            } finally {
                try { connection.setAutoCommit(true); } catch (SQLException exception) {
                    throw new IllegalStateException("Could not restore local database transaction mode", exception);
                }
            }
        }
        return change.result();
    }

    @Override
    public synchronized Ticket find(String id) {
        try (PreparedStatement statement = connection.prepareStatement("SELECT body FROM tickets WHERE id = ?")) {
            statement.setString(1, id);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? mapper.readValue(result.getString(1), Ticket.class) : null;
            }
        } catch (Exception exception) {
            throw new IllegalStateException("Could not load automation record", exception);
        }
    }

    @Override
    public synchronized List<Ticket> list(Instant since) {
        try (PreparedStatement statement = connection.prepareStatement(
            "SELECT body FROM tickets WHERE updated >= ? ORDER BY updated DESC")) {
            statement.setLong(1, since.toEpochMilli());
            try (ResultSet result = statement.executeQuery()) {
                List<Ticket> tickets = new ArrayList<>();
                while (result.next()) {
                    tickets.add(mapper.readValue(result.getString(1), Ticket.class));
                }
                return tickets;
            }
        } catch (Exception exception) {
            throw new IllegalStateException("Could not list automation records", exception);
        }
    }

    @Override
    public synchronized OperationalSettings settings() {
        try (PreparedStatement statement = connection.prepareStatement("SELECT body FROM app_configuration WHERE name = 'operations'");
             ResultSet result = statement.executeQuery()) {
            return result.next() ? mapper.readValue(result.getString(1), OperationalSettings.class) : null;
        } catch (Exception exception) {
            throw new IllegalStateException("Could not load operational settings", exception);
        }
    }

    @Override
    public synchronized void saveSettings(OperationalSettings settings) {
        try (PreparedStatement statement = connection.prepareStatement("MERGE INTO app_configuration KEY(name) VALUES ('operations', ?)")) {
            statement.setString(1, mapper.writeValueAsString(settings));
            statement.executeUpdate();
        } catch (Exception exception) {
            throw new IllegalStateException("Could not persist operational settings", exception);
        }
    }

    @Scheduled(fixedDelay = 3_600_000)
    public synchronized void purgeExpired() throws SQLException {
        long cutoff = Instant.now().minus(Duration.ofDays(retentionDays)).toEpochMilli();
        try (PreparedStatement tickets = connection.prepareStatement("DELETE FROM tickets WHERE updated < ?");
             PreparedStatement events = connection.prepareStatement("DELETE FROM ticket_events WHERE received < ?")) {
            tickets.setLong(1, cutoff);
            tickets.executeUpdate();
            events.setLong(1, cutoff);
            events.executeUpdate();
        }
    }

    @PreDestroy
    public void close() throws SQLException { connection.close(); }
}
