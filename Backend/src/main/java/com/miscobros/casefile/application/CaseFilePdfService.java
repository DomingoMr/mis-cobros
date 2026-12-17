package com.miscobros.casefile.application;

import com.miscobros.casefile.api.CaseFileDetailResponse;
import com.miscobros.casefile.api.NotificationScheduleItemResponse;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class CaseFilePdfService {
    private static final int PAGE_WIDTH = 595;
    private static final int PAGE_HEIGHT = 842;
    private static final int LEFT_MARGIN = 50;
    private static final int BOTTOM_MARGIN = 56;
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final CaseFileQueryService caseFileQueryService;

    CaseFilePdfService(CaseFileQueryService caseFileQueryService) {
        this.caseFileQueryService = caseFileQueryService;
    }

    public byte[] generateCaseFilePdf(java.util.UUID caseFileId) {
        CaseFileDetailResponse caseFile = caseFileQueryService.getCaseFile(caseFileId);
        PdfDocument document = new PdfDocument();

        document.heading("MC Fintech Notificaciones - Informe de evidencia");
        document.text("ID expediente: " + caseFile.id());
        document.text("Numero de expediente: " + caseFile.caseNumber());
        document.text("Estado expediente: " + lifecycleStatusLabel(caseFile.status()));
        document.text("Fecha de creacion: " + DATE_TIME_FORMATTER.format(caseFile.createdAt().atZone(ZoneId.systemDefault())));
        document.blank();

        document.section("Clasificacion documental");
        document.text("Procedimiento: " + caseFile.procedureType());
        document.text("Categoria documental: " + caseFile.documentCategory());
        document.text("Asunto: " + caseFile.subject());
        document.text("Unidad responsable: " + caseFile.responsibleUnit());
        document.text("Responsable: " + caseFile.responsiblePerson());
        document.text("Vencimiento: " + DATE_FORMATTER.format(caseFile.responseDeadline()));
        document.blank();

        document.section("Destinatario");
        document.text("Nombre o denominacion social: " + caseFile.recipient().name());
        document.text("NIF/CIF: " + caseFile.recipient().taxId());
        document.text("Direccion postal: " + caseFile.recipient().postalAddress());
        document.text("Correo electronico: " + caseFile.recipient().email());
        document.text("Telefono: " + caseFile.recipient().phone());
        document.blank();

        document.section("Unidad emisora");
        document.text("Administracion: " + caseFile.sender().administrationName());
        document.text("Unidad: " + caseFile.sender().unitName());
        document.text("Correo electronico: " + caseFile.sender().email());
        document.text("Telefono: " + caseFile.sender().phone());
        document.blank();

        document.section("Comunicacion");
        document.text("Plantilla: " + caseFile.templateName());
        document.text("Prioridad: " + caseFile.priority());
        document.text("Titulo: " + caseFile.communicationTitle());
        document.text("Contenido: " + caseFile.communicationBody());
        document.blank();

        document.section("Registro blockchain");
        document.text("Estado blockchain: " + blockchainStatusLabel(caseFile.blockchainStatus()));
        document.text("ID on-chain: " + caseFile.onchainRecordId());
        document.text("Commitment: " + caseFile.commitment());
        for (var transaction : caseFile.blockchainTransactions()) {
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

        document.section("Calendario y estado de envios");
        document.text("Avisos procesados: " + caseFile.completedNotifications());
        document.text("Avisos pendientes: " + caseFile.pendingNotifications());
        document.text("La aceptacion del proveedor no acredita la entrega ni la lectura del mensaje.");
        for (NotificationScheduleItemResponse item : caseFile.notificationSchedule()) {
            document.text(
                "Aviso " + item.sequenceNumber()
                    + " - " + DATE_FORMATTER.format(item.scheduledDate())
                    + " - " + String.join(" + ", item.channels())
                    + " - " + timelineStatusLabel(item.timelineStatus())
                    + " - Estado envio: " + notificationStatusLabel(item.status()));
        }

        return document.toBytes();
    }

    private String lifecycleStatusLabel(String status) {
        return switch (status) {
            case "ACTIVE" -> "En curso";
            case "PAUSED" -> "Suspendido";
            case "CLOSING" -> "Cierre solicitado";
            case "CANCELLING" -> "Cancelacion solicitada";
            case "CANCELLED" -> "Cancelado";
            case "CLOSED" -> "Cerrado";
            default -> status;
        };
    }

    private String blockchainStatusLabel(String status) {
        return switch (status) {
            case "PENDING_ONCHAIN", "PENDING" -> "Pendiente de envio a blockchain";
            case "PREPARED" -> "Preparada para envio a blockchain";
            case "SUBMITTED" -> "Enviada; confirmacion pendiente";
            case "CONFIRMED" -> "Confirmada en blockchain";
            case "SENT" -> "Enviada; confirmacion sin verificar";
            case "FAILED_RETRYABLE" -> "Pendiente de reintento";
            case "FAILED_FINAL" -> "Fallo definitivo";
            default -> status;
        };
    }

    private String blockchainActionLabel(String action) {
        return switch (action) {
            case "CREATE_CASE_FILE" -> "Creacion de expediente";
            case "REGISTER_NOTIFICATION" -> "Registro de notificacion";
            case "CLOSE_CASE_FILE" -> "Cierre de expediente";
            case "CANCEL_CASE_FILE" -> "Cancelacion de expediente";
            default -> action;
        };
    }

    private String blockchainTransactionStatusLabel(String status) {
        return blockchainStatusLabel(status);
    }

    private String nullSafe(String value) {
        return value == null ? "Pendiente" : value;
    }

    private String timelineStatusLabel(String status) {
        return switch (status) {
            case "COMPLETED" -> "Procesado";
            case "PENDING" -> "Pendiente";
            case "PROCESSING" -> "En curso";
            case "UNKNOWN" -> "Resultado desconocido";
            case "FAILED" -> "Fallido";
            default -> status;
        };
    }

    private String notificationStatusLabel(String status) {
        return switch (status) {
            case "PENDING" -> "Pendiente de envio";
            case "SENDING" -> "Envio en curso";
            case "SENT" -> "Aceptado por el proveedor";
            case "SKIPPED" -> "Envio omitido";
            case "FAILED_RETRYABLE" -> "Pendiente de reintento";
            case "FAILED_FINAL" -> "Envio fallido";
            case "PARTIAL" -> "Envio parcial";
            case "DELIVERY_UNKNOWN" -> "Resultado del envio desconocido";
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
