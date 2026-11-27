package com.wso.automation.service;

import com.wso.automation.dto.Views.TicketFilter;
import com.wso.automation.exception.ApiException;
import com.wso.automation.mapper.TicketViews;
import com.wso.automation.model.Records.Ticket;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class Reports {
    private static final List<String> HEADERS = List.of("Ticket number", "Environment", "User role", "Classification",
        "Investigation finding", "Recommendation", "Status", "Processing duration (seconds)", "Investigation date");
    private final TicketQueries queries;

    public Reports(TicketQueries queries) { this.queries = queries; }

    public byte[] export(TicketFilter filter, String format) throws IOException {
        List<Ticket> tickets = queries.filtered(filter);
        if (tickets.size() > 5000) { throw new ApiException(HttpStatus.BAD_REQUEST, "Narrow the filters to 5,000 tickets or fewer"); }
        List<List<String>> rows = new ArrayList<>();
        rows.add(HEADERS);
        tickets.stream().map(Reports::values).forEach(rows::add);
        return switch (format) {
            case "csv" -> csv(rows);
            case "xlsx" -> xlsx(rows);
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "Unsupported report format");
        };
    }

    private static List<String> values(Ticket ticket) {
        return List.of(ticket.event.number(), ticket.event.environment(), TicketViews.role(ticket).name(),
            TicketViews.category(ticket).name(),
            ticket.investigation == null ? "" : ticket.investigation.verifiedDefect() ? "Verified roster inconsistency" : "No verified roster inconsistency",
            ticket.recommendation == null ? "" : ticket.recommendation.nextAction(),
            ticket.status.name(), Objects.toString(TicketViews.seconds(ticket), ""),
            ticket.investigation == null ? "" : ticket.investigation.date().toString());
    }

    static String safe(String value) {
        String leading = value.stripLeading();
        if (value.startsWith("\t") || value.startsWith("\r") || value.startsWith("\n")
            || (!leading.isEmpty() && "=+-@＝＋－＠".indexOf(leading.charAt(0)) >= 0)) {
            return "'" + value;
        }
        return value;
    }

    private static byte[] csv(List<List<String>> rows) {
        StringBuilder body = new StringBuilder();
        for (List<String> row : rows) {
            body.append(String.join(",", row.stream().map(Reports::safe)
                .map(value -> "\"" + value.replace("\"", "\"\"") + "\"").toList())).append("\r\n");
        }
        return body.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] xlsx(List<List<String>> rows) throws IOException {
        try (XSSFWorkbook book = new XSSFWorkbook(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            var sheet = book.createSheet("Investigations");
            for (int i = 0; i < rows.size(); i++) {
                var row = sheet.createRow(i);
                for (int column = 0; column < rows.get(i).size(); column++) {
                    row.createCell(column).setCellValue(safe(rows.get(i).get(column)));
                }
            }
            sheet.createFreezePane(0, 1);
            for (int column = 0; column < HEADERS.size(); column++) { sheet.setColumnWidth(column, 24 * 256); }
            book.write(bytes);
            return bytes.toByteArray();
        }
    }
}
