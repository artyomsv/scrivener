// Part 08, section 3.2. The first part of a key is what a lock clears: all keys with "open". The
// second part is the kind of GET /api/changes, so that one notice marks all queries of its kind as
// old. Data without a notice has a kind of its own.

/** Each path that a page reads and keeps in memory. queryKeys.test.ts compares it with README 8. */
export const READS = {
  "/api/public-config": ["login", "public_config"],
  "/api/me": ["login", "me"],
  "/api/account": ["login", "account"],
  // Needs no open vault, but then it holds the names of the vault, the persons and the methods.
  "/api/vault": ["open", "vault"],
  "/api/vault/key-change": ["open", "key_change"],
  "/api/vault/sessions": ["login", "vault_session"],
  "/api/uploads": ["open", "upload"],
  "/api/uploads/{uploadId}": ["open", "upload"],
  "/api/uploads/{uploadId}/split-plan": ["open", "split_plan"],
  "/api/documents/query": ["open", "document"],
  "/api/documents/{documentId}": ["open", "document"],
  "/api/documents/{documentId}/pages/{page}/text": ["open", "document"],
  "/api/documents/{documentId}/values": ["open", "value_set"],
  "/api/documents/{documentId}/values/{valueId}/history": ["open", "value_set"],
  "/api/search": ["open", "document"],
  "/api/exports/{exportId}": ["open", "export"],
  "/api/jobs": ["login", "job"],
  "/api/jobs/{jobId}": ["login", "job"],
  "/api/ai/providers": ["login", "ai_provider"],
  "/api/ai/use": ["login", "ai_use"],
  "/api/consents": ["login", "consent"],
  "/api/agent/runs/preview": ["open", "agent_run"],
  "/api/agent/runs": ["open", "agent_run"],
  "/api/agent/runs/{runId}": ["open", "agent_run"],
  "/api/agent/runs/{runId}/proposals": ["open", "proposal"],
  "/api/open-questions": ["open", "open_question"],
  "/api/corpus/sources": ["login", "corpus"],
  "/api/corpus/versions/{versionId}": ["login", "corpus"],
  "/api/corpus/versions/{versionId}/pages/{page}/text": ["login", "corpus"],
  "/api/periods": ["open", "period"],
  "/api/periods/{periodId}": ["open", "period"],
  "/api/periods/{periodId}/checklist": ["open", "period"],
  "/api/periods/{periodId}/overview": ["open", "period"],
  "/api/periods/compare": ["open", "period"],
  "/api/filings/{filingId}": ["open", "filing"],
  "/api/filings/{filingId}/guide": ["open", "filing"],
  "/api/filings/{filingId}/attachments": ["open", "filing"],
  "/api/frozen-filings/{frozenFilingId}": ["open", "frozen_filing"],
  "/api/access-log": ["login", "access_log"],
  "/api/admin/corpus/sources": ["login", "corpus"],
  "/api/admin/corpus/versions/{versionId}/comparison": ["login", "corpus"],
  "/api/admin/ops/jobs": ["login", "operations"],
  "/api/admin/ops/users": ["login", "operations"],
  "/api/admin/ops/system": ["login", "operations"],
} as const satisfies Readonly<
  Record<string, readonly ["open" | "login", string]>
>;

/** A page adds its keys here, always from the start that its path has in READS. */
export const keys = {
  open: ["open"],
  document: (id: string) =>
    [...READS["/api/documents/{documentId}"], id] as const,
  values: (id: string) =>
    [...READS["/api/documents/{documentId}/values"], id] as const,
  documentList: (query: object) =>
    [...READS["/api/documents/query"], "list", query] as const,
  jobs: () => READS["/api/jobs"],
  unlockMethods: (isOpen: boolean) => [...READS["/api/vault"], isOpen] as const,
  consents: () => READS["/api/consents"],
} as const;
