import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  cancelCaseFile, closeCaseFile, createCaseFile, downloadCaseFilePdf, getCaseFile, listCaseFiles,
  pauseCaseFile, resumeCaseFile, simulateNotification, type CreateCaseFileRequest,
} from "./caseFiles";
import { setApiAccessToken } from "./http";

const fetchMock = vi.fn<typeof fetch>();

beforeEach(() => {
  vi.stubGlobal("fetch", fetchMock);
  vi.stubEnv("VITE_API_BASE_URL", "http://localhost:8080");
  fetchMock.mockReset();
  setApiAccessToken();
});

afterEach(() => {
  setApiAccessToken();
  vi.unstubAllEnvs();
  vi.unstubAllGlobals();
});

describe("case file API authorization", () => {
  it("uses the authenticated transport for reads, creation, lifecycle, notifications and PDF", async () => {
    setApiAccessToken("current-access-token");
    fetchMock.mockImplementation(async (url) => String(url).endsWith("/pdf")
      ? new Response("%PDF", { headers: { "Content-Type": "application/pdf" } })
      : Response.json({}));

    await listCaseFiles();
    await getCaseFile("case-one");
    await createCaseFile(request());
    await pauseCaseFile("case-one");
    await resumeCaseFile("case-one");
    await cancelCaseFile("case-one");
    await closeCaseFile("case-one");
    await simulateNotification("case-one", 1);
    const pdf = await downloadCaseFilePdf("case-one");

    expect(fetchMock).toHaveBeenCalledTimes(9);
    for (const [, options] of fetchMock.mock.calls) {
      expect(new Headers(options?.headers).get("Authorization")).toBe("Bearer current-access-token");
      expect(options?.credentials).toBe("omit");
      expect(options?.redirect).toBe("error");
    }
    expect(pdf.type).toBe("application/pdf");
    const creationOptions = fetchMock.mock.calls[2][1];
    expect(new Headers(creationOptions?.headers).get("Idempotency-Key")).toBeTruthy();
    expect(JSON.parse(String(creationOptions?.body))).toEqual(request());
  });

  it("encodes case identifiers as a single segment rather than allowing traversal or query injection", async () => {
    fetchMock.mockResolvedValueOnce(Response.json({}));
    const id = "../../other?access_token=secret#fragment";
    await getCaseFile(id);
    const url = new URL(String(fetchMock.mock.calls[0][0]));
    expect(url.pathname).toBe(`/api/v1/case-files/${encodeURIComponent(id)}`);
    expect(url.search).toBe("");
    expect(url.hash).toBe("");
  });

  it.each([".", "..", ""])("does not normalize an invalid identifier into another route: %s", async (id) => {
    await expect(getCaseFile(id)).rejects.toMatchObject({ status: 0 });
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it.each([0, -1, 1.5, Number.NaN])("rejects an invalid sequence instead of constructing a request: %s", async (sequence) => {
    await expect(simulateNotification("case-one", sequence)).rejects.toMatchObject({ status: 0 });
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("treats a forbidden PDF as an authorization failure, never as a downloadable document", async () => {
    fetchMock.mockResolvedValueOnce(Response.json({ detail: "Forbidden" }, { status: 403 }));
    await expect(downloadCaseFilePdf("case-one")).rejects.toMatchObject({ status: 403 });
  });

  it("forwards cancellation of a protected read", async () => {
    const controller = new AbortController();
    fetchMock.mockImplementationOnce((_url, options) => new Promise<Response>((_resolve, reject) => {
      options?.signal?.addEventListener("abort", () => reject(new DOMException("Cancelled", "AbortError")));
    }));
    const pending = listCaseFiles(controller.signal);
    controller.abort();
    await expect(pending).rejects.toMatchObject({ name: "AbortError" });
  });
});

function request(): CreateCaseFileRequest {
  return {
    caseFile: {
      caseNumber: "TEST-ONE", procedureType: "Local test", documentCategory: "Test",
      subject: "Synthetic case", description: "Synthetic test data", responsibleUnit: "Tests",
      responsiblePerson: "Test person",
    },
    recipient: {
      name: "Synthetic recipient", taxId: "TEST", postalAddress: "Synthetic address",
      email: "recipient@example.invalid", phone: "+34000000000",
    },
    sender: {
      administrationName: "Test entity", unitName: "Tests", email: "sender@example.invalid", phone: "+34000000000",
    },
    communication: {
      title: "Synthetic notice", body: "Synthetic content", templateName: "Test", priority: "NORMAL", responseDeadline: "2030-01-01",
    },
    evidenceNoticeAccepted: true,
  };
}
