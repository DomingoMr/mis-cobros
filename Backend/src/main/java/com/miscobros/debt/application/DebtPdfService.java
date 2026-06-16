package com.miscobros.debt.application;

import com.miscobros.debt.api.DebtDetailResponse;
import com.miscobros.debt.api.NotificationScheduleItemResponse;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class DebtPdfService {
    private static final int PAGE_WIDTH = 595;
    private static final int PAGE_HEIGHT = 842;
    private static final int LEFT_MARGIN = 50;
    private static final int BOTTOM_MARGIN = 56;
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final DebtQueryService debtQueryService;

    DebtPdfService(DebtQueryService debtQueryService) {
        this.debtQueryService = debtQueryService;
    }

    public byte[] generateDebtClaimPdf(java.util.UUID debtId) {
        DebtDetailResponse debt = debtQueryService.getDebt(debtId);
        PdfDocument document = new PdfDocument();

        document.heading("MisCobros - Informe de reclamacion");
        document.text("ID reclamacion: " + debt.id());
        document.text("Estado reclamacion: " + lifecycleStatusLabel(debt.status()));
        document.text("Fecha de creacion: " + DATE_TIME_FORMATTER.format(debt.createdAt().atZone(ZoneId.systemDefault())));
        document.blank();

        document.section("Datos del deudor");
        document.text("Nombre o denominacion social: " + debt.debtor().name());
        document.text("NIF/CIF: " + debt.debtor().taxId());
        document.text("Direccion postal: " + debt.debtor().postalAddress());
        document.text("Correo electronico: " + debt.debtor().email());
        document.text("Telefono: " + debt.debtor().phone());
        document.blank();

        document.section("Datos del acreedor");
        document.text("Correo electronico: " + debt.creditor().email());
        document.text("Telefono: " + debt.creditor().phone());
        document.text("IBAN: " + debt.creditor().iban());
        document.blank();

        document.section("Datos de la deuda");
        document.text("Cantidad: " + formatAmount(debt.amount()));
        document.text("Fecha de origen: " + DATE_FORMATTER.format(debt.originDate()));
        document.text("Motivo: " + debt.reason());
        document.blank();

        document.section("Registro blockchain");
        document.text("Estado blockchain: " + blockchainStatusLabel(debt.blockchainStatus()));
        document.text("ID on-chain: " + debt.onchainDebtId());
        document.text("Commitment: " + debt.commitment());
        for (var transaction : debt.blockchainTransactions()) {
            document.text("Transaccion: " + blockchainActionLabel(transaction.action()));
            document.text("ID transaccion interna: " + transaction.id());
            document.text("Estado: " + blockchainTransactionStatusLabel(transaction.status()));
            if (transaction.notificationSequenceNumber() != null) {
                document.text("Aviso asociado: " + transaction.notificationSequenceNumber());
            }
            document.text("Chain ID: " + (transaction.chainId() == null ? "Pendiente" : transaction.chainId()));
            document.text("Contrato: " + nullSafe(transaction.contractAddress()));
            document.text("Cuenta emisora: " + nullSafe(transaction.fromAddress()));
            document.text("Hash: " + nullSafe(transaction.transactionHash()));
            if (transaction.errorMessage() != null) {
                document.text("Error: " + transaction.errorMessage());
            }
            document.blank();
        }
        document.blank();

        document.section("Calendario y avisos registrados");
        document.text("Avisos realizados: " + debt.completedNotifications());
        document.text("Avisos pendientes: " + debt.pendingNotifications());
        for (NotificationScheduleItemResponse item : debt.notificationSchedule()) {
            document.text(
                "Aviso " + item.sequenceNumber()
                    + " - " + DATE_FORMATTER.format(item.scheduledDate())
                    + " - " + String.join(" + ", item.channels())
                    + " - " + timelineStatusLabel(item.timelineStatus())
                    + " - Estado envio: " + item.status());
        }

        return document.toBytes();
    }

    private String formatAmount(BigDecimal amount) {
        return amount.toPlainString() + " EUR";
    }

    private String lifecycleStatusLabel(String status) {
        return switch (status) {
            case "ACTIVE" -> "Activa";
            case "PAUSED" -> "Pausada";
            case "CANCELLED" -> "Cancelada";
            case "CLOSED" -> "Cerrada";
            default -> status;
        };
    }

    private String blockchainStatusLabel(String status) {
        return switch (status) {
            case "PENDING_ONCHAIN" -> "Pendiente blockchain";
            case "SENT" -> "Registrada blockchain";
            case "FAILED_RETRYABLE" -> "Reintento blockchain";
            default -> status;
        };
    }

    private String blockchainActionLabel(String action) {
        return switch (action) {
            case "CREATE_DEBT" -> "Creacion de reclamacion";
            case "REGISTER_NOTIFICATION" -> "Registro de notificacion";
            case "CLOSE_DEBT" -> "Cierre de reclamacion";
            case "CANCEL_DEBT" -> "Cancelacion de reclamacion";
            default -> action;
        };
    }

    private String blockchainTransactionStatusLabel(String status) {
        return switch (status) {
            case "PENDING" -> "Pendiente de envio";
            case "SENT" -> "Enviada a blockchain";
            case "FAILED_RETRYABLE" -> "Fallida, reintentable";
            default -> status;
        };
    }

    private String nullSafe(String value) {
        return value == null ? "Pendiente" : value;
    }

    private String timelineStatusLabel(String status) {
        return switch (status) {
            case "COMPLETED" -> "Realizado";
            case "PENDING" -> "Pendiente";
            default -> status;
        };
    }

    private static final class PdfDocument {
        private final List<List<PdfLine>> pages = new ArrayList<>();
        private List<PdfLine> currentPage = new ArrayList<>();
        private int y = PAGE_HEIGHT - 52;

        PdfDocument() {
            pages.add(currentPage);
        }

        void heading(String text) {
            addWrapped(text, 18, 22, 58);
        }

        void section(String text) {
            ensureSpace(42);
            addWrapped(text, 13, 18, 76);
        }

        void text(String text) {
            addWrapped(text, 10, 14, 95);
        }

        void blank() {
            y -= 10;
        }

        byte[] toBytes() {
            return PdfWriter.write(pages);
        }

        private void addWrapped(String text, int fontSize, int leading, int maxChars) {
            for (String line : wrap(text, maxChars)) {
                ensureSpace(leading);
                currentPage.add(new PdfLine(line, fontSize, y));
                y -= leading;
            }
        }

        private void ensureSpace(int requiredHeight) {
            if (y - requiredHeight >= BOTTOM_MARGIN) {
                return;
            }
            currentPage = new ArrayList<>();
            pages.add(currentPage);
            y = PAGE_HEIGHT - 52;
        }

        private List<String> wrap(String value, int maxChars) {
            String normalized = asciiSafe(value);
            List<String> wrapped = new ArrayList<>();
            StringBuilder current = new StringBuilder();
            for (String word : normalized.split("\\s+")) {
                if (current.length() == 0) {
                    current.append(word);
                } else if (current.length() + word.length() + 1 <= maxChars) {
                    current.append(' ').append(word);
                } else {
                    wrapped.add(current.toString());
                    current = new StringBuilder(word);
                }
            }
            if (!current.isEmpty()) {
                wrapped.add(current.toString());
            }
            return wrapped.isEmpty() ? List.of("") : wrapped;
        }

        private String asciiSafe(String value) {
            return Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .replaceAll("[^\\x20-\\x7E]", "?");
        }
    }

    private record PdfLine(String text, int fontSize, int y) {
    }

    private static final class PdfWriter {
        private PdfWriter() {
        }

        static byte[] write(List<List<PdfLine>> pages) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            List<Integer> offsets = new ArrayList<>();
            write(output, "%PDF-1.4\n");

            writeObject(output, offsets, 1, "<< /Type /Catalog /Pages 2 0 R >>");
            writeObject(output, offsets, 2, pagesObject(pages.size()));

            int fontObjectId = 3 + pages.size() * 2;
            for (int index = 0; index < pages.size(); index++) {
                int pageObjectId = 3 + index * 2;
                int contentObjectId = pageObjectId + 1;
                writeObject(output, offsets, pageObjectId, pageObject(contentObjectId, fontObjectId));
                writeStreamObject(output, offsets, contentObjectId, pageContent(pages.get(index)));
            }

            writeObject(output, offsets, fontObjectId,
                "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>");

            int xrefStart = output.size();
            write(output, "xref\n0 " + (offsets.size() + 1) + "\n");
            write(output, "0000000000 65535 f \n");
            for (Integer offset : offsets) {
                write(output, String.format("%010d 00000 n \n", offset));
            }
            write(output, "trailer\n<< /Size " + (offsets.size() + 1) + " /Root 1 0 R >>\n");
            write(output, "startxref\n" + xrefStart + "\n%%EOF");
            return output.toByteArray();
        }

        private static String pagesObject(int pageCount) {
            StringBuilder kids = new StringBuilder();
            for (int index = 0; index < pageCount; index++) {
                kids.append(3 + index * 2).append(" 0 R ");
            }
            return "<< /Type /Pages /Kids [" + kids + "] /Count " + pageCount + " >>";
        }

        private static String pageObject(int contentObjectId, int fontObjectId) {
            return "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 " + PAGE_WIDTH + " " + PAGE_HEIGHT
                + "] /Resources << /Font << /F1 " + fontObjectId + " 0 R >> >> /Contents "
                + contentObjectId + " 0 R >>";
        }

        private static String pageContent(List<PdfLine> lines) {
            StringBuilder content = new StringBuilder();
            for (PdfLine line : lines) {
                content.append("BT /F1 ")
                    .append(line.fontSize())
                    .append(" Tf ")
                    .append(LEFT_MARGIN)
                    .append(' ')
                    .append(line.y())
                    .append(" Td (")
                    .append(escapePdfString(line.text()))
                    .append(") Tj ET\n");
            }
            return content.toString();
        }

        private static void writeObject(ByteArrayOutputStream output, List<Integer> offsets, int id, String body) {
            offsets.add(output.size());
            write(output, id + " 0 obj\n" + body + "\nendobj\n");
        }

        private static void writeStreamObject(ByteArrayOutputStream output, List<Integer> offsets, int id, String body) {
            offsets.add(output.size());
            byte[] bodyBytes = body.getBytes(StandardCharsets.ISO_8859_1);
            write(output, id + " 0 obj\n<< /Length " + bodyBytes.length + " >>\nstream\n");
            output.writeBytes(bodyBytes);
            write(output, "endstream\nendobj\n");
        }

        private static String escapePdfString(String value) {
            return value
                .replace("\\", "\\\\")
                .replace("(", "\\(")
                .replace(")", "\\)");
        }

        private static void write(ByteArrayOutputStream output, String value) {
            output.writeBytes(value.getBytes(StandardCharsets.ISO_8859_1));
        }
    }
}
