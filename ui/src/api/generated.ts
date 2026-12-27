// Made from openapi.json by "npm run api-types". Never change it by hand: a test makes it again
// (part 03, section 16).

export interface paths {
    "/api/account": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["accountGet"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch: operations["accountChange"];
        trace?: never;
    };
    "/api/account/deletion": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post: operations["accountDelete"];
        delete: operations["accountDeletionCancel"];
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/ai/providers": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["aiProviderList"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/auth/callback": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["loginCallback"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/auth/login": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["loginStart"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/changes": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["changesGet"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/filings/{filingId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["filingGet"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch: operations["filingChange"];
        trace?: never;
    };
    "/api/me": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["meGet"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/periods": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["periodList"];
        put?: never;
        post: operations["periodCreate"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/periods/{periodId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["periodGet"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/periods/{periodId}/filing": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post: operations["filingCreate"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/public-config": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["publicConfigGet"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/uploads": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post: operations["uploadCreate"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/uploads/{uploadId}/content": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put: operations["uploadContentSend"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/vault": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["vaultGet"];
        put?: never;
        post: operations["vaultCreate"];
        delete?: never;
        options?: never;
        head?: never;
        patch: operations["vaultChange"];
        trace?: never;
    };
    "/api/vault/activity": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post: operations["sessionKeepOpen"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/vault/checks": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post: operations["checkStart"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/vault/checks/{checkId}/unlock-key": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put: operations["checkUnlockKeySend"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/vault/lock": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post: operations["vaultLock"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/vault/methods": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post: operations["methodAdd"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/vault/methods/{methodId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch: operations["methodChange"];
        trace?: never;
    };
    "/api/vault/sessions": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["sessionList"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/vault/sessions/{sessionId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post?: never;
        delete: operations["sessionEnd"];
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
}
export type webhooks = Record<string, never>;
export interface components {
    schemas: {
        AccountChange: {
            language?: components["schemas"]["Language"];
            /** Format: int64 */
            monthLimitMicros?: number | null;
        };
        AccountDeletion: {
            dueAt: components["schemas"]["Instant"];
            state: components["schemas"]["AccountDeletionState"];
        };
        /** @enum {string} */
        AccountDeletionState: "PLANNED" | "RUNNING";
        /** @enum {string} */
        AccountState: "ACTIVE" | "CLOSING";
        AccountView: {
            deletion?: components["schemas"]["AccountDeletion"];
            language: components["schemas"]["Language"];
            /** Format: int64 */
            maxMonthLimitMicros: number;
            /** Format: int64 */
            monthLimitMicros: number;
            state: components["schemas"]["AccountState"];
        };
        /** @enum {string} */
        AppState: "ANONYMOUS" | "NO_VAULT" | "SETUP" | "LOCKED" | "OPEN" | "CLOSING";
        ChangeItem: {
            id: components["schemas"]["UUID"];
            kind: components["schemas"]["ChangeKind"];
            /** Format: int32 */
            version?: number;
        };
        /** @enum {string} */
        ChangeKind: "vault" | "unlock_method" | "vault_session" | "key_change" | "upload" | "document" | "value_set" | "split_plan" | "job" | "agent_run" | "proposal" | "open_question" | "period" | "filing" | "frozen_filing" | "consent" | "ai_use" | "account";
        Changes: {
            appState: components["schemas"]["AppState"];
            cursor: string;
            idleEndsAt?: components["schemas"]["Instant"];
            items: components["schemas"]["ChangeItem"][];
            reset: boolean;
            totalEndsAt?: components["schemas"]["Instant"];
        };
        /** @enum {string} */
        CheckPurpose: "UNLOCK" | "ENROL_METHOD" | "TEST_METHOD" | "REPLACE_VAULT_CODE" | "REPLACE_RECOVERY_KEY" | "LOST_METHOD" | "EXPORT" | "GIVE_CONSENT" | "DELETE_ACCOUNT" | "INVITE_MEMBER";
        /** @enum {string} */
        CheckState: "STARTED" | "PASSED" | "USED" | "FAILED" | "EXPIRED";
        CheckView: {
            expiresAt: components["schemas"]["Instant"];
            id: components["schemas"]["UUID"];
            methodId: components["schemas"]["UUID"];
            purpose: components["schemas"]["CheckPurpose"];
            state: components["schemas"]["CheckState"];
            vaultId: components["schemas"]["UUID"];
        };
        /** @enum {string} */
        DeviceType: "DESKTOP" | "PHONE" | "TABLET" | "OTHER";
        FilingChange: {
            remove?: string[];
            set?: components["schemas"]["OwnEntry"][];
            /** Format: int32 */
            version: number;
        };
        /** @enum {string} */
        FilingState: "DRAFT" | "READY" | "FROZEN";
        FilingView: {
            entries: components["schemas"]["OwnEntry"][];
            frozen: components["schemas"]["FrozenCopy"][];
            id: components["schemas"]["UUID"];
            packVersion: string;
            periodId: components["schemas"]["UUID"];
            state: components["schemas"]["FilingState"];
            /** Format: int32 */
            version: number;
        };
        FrozenCopy: {
            createdAt: components["schemas"]["Instant"];
            filedOn: components["schemas"]["LocalDate"];
            id: components["schemas"]["UUID"];
        };
        /**
         * Format: date-time
         * @example 2022-03-10T16:15:50Z
         */
        Instant: string;
        ItemsPeriodView: {
            items: components["schemas"]["PeriodView"][];
        };
        ItemsProviderView: {
            items: components["schemas"]["ProviderView"][];
        };
        ItemsSessionView: {
            items: components["schemas"]["SessionView"][];
        };
        /** @enum {string} */
        KeyChangeKind: "RELOCK" | "REENCRYPT";
        /** @enum {string} */
        KeyChangeState: "KEY_CHANGED" | "RELOCKING" | "REENCRYPTING" | "DONE";
        KeyChangeView: {
            /** Format: int64 */
            doneRows: number;
            finishedAt?: components["schemas"]["Instant"];
            kind: components["schemas"]["KeyChangeKind"];
            startedAt: components["schemas"]["Instant"];
            state: components["schemas"]["KeyChangeState"];
            /** Format: int64 */
            totalRows: number;
        };
        /** @enum {string} */
        Language: "de" | "en";
        /**
         * Format: date
         * @example 2022-03-10
         */
        LocalDate: string;
        LockRequest: {
            scope: components["schemas"]["LockScope"];
        };
        /** @enum {string} */
        LockScope: "THIS" | "ALL";
        Me: {
            appState: components["schemas"]["AppState"];
            email?: string;
            idleEndsAt?: components["schemas"]["Instant"];
            language?: components["schemas"]["Language"];
            loginMark?: string;
            name?: string;
            roles: components["schemas"]["Role"][];
            totalEndsAt?: components["schemas"]["Instant"];
            version: string;
        };
        MethodChange: {
            label: string;
        };
        /** @enum {string} */
        MethodKind: "VAULT_CODE" | "RECOVERY_KEY";
        /** @enum {string} */
        MethodState: "UNTESTED" | "ENROLLED" | "ACTIVE";
        MethodView: {
            contentDamaged?: boolean;
            createdAt: components["schemas"]["Instant"];
            id: components["schemas"]["UUID"];
            /** Format: int32 */
            keyNumber?: number;
            kind: components["schemas"]["MethodKind"];
            label?: string;
            lastUsedAt?: components["schemas"]["Instant"];
            oldKeyMissing?: boolean;
            state: components["schemas"]["MethodState"];
        };
        ModelGroup: {
            id: string;
            name: string;
        };
        Money: {
            amount: string;
            currency: string;
        };
        NewAccountDeletion: Record<string, never>;
        NewFiling: Record<string, never>;
        NewMethod: {
            kind: components["schemas"]["MethodKind"];
            label?: string;
            replaces?: components["schemas"]["UUID"];
        };
        NewPeriod: {
            packId: string;
            /** Format: int32 */
            year: number;
        };
        NewUpload: {
            mediaType: string;
            name: string;
            /** Format: int64 */
            sizeBytes: number;
        };
        NewVault: {
            restart?: boolean;
        };
        OwnEntry: {
            amount?: components["schemas"]["Money"];
            fieldId: string;
            note?: string;
            text?: string;
        };
        PeriodFiling: {
            id: components["schemas"]["UUID"];
            state: components["schemas"]["FilingState"];
        };
        PeriodView: {
            contentDamaged?: boolean;
            filing?: components["schemas"]["PeriodFiling"];
            id: components["schemas"]["UUID"];
            oldKeyMissing?: boolean;
            packId?: string;
            support?: components["schemas"]["YearSupport"];
            /** Format: int32 */
            version: number;
            /** Format: int32 */
            year?: number;
        };
        Person: {
            /** Format: int32 */
            birthYear?: number;
            name: string;
            personId?: components["schemas"]["UUID"];
            role: components["schemas"]["PersonRole"];
        };
        /** @enum {string} */
        PersonRole: "PRIMARY" | "PARTNER" | "CHILD" | "OTHER";
        ProviderView: {
            country: string;
            id: string;
            isDefault: boolean;
            modelGroups: components["schemas"]["ModelGroup"][];
            name: string;
            retentionClass: string;
            textVersion: string;
        };
        PublicConfig: {
            appName: string;
            features: string[];
            languages: components["schemas"]["Language"][];
            limits: components["schemas"]["PublicLimits"];
            version: string;
        };
        PublicLimits: {
            /** Format: int64 */
            fileBytes: number;
            /** Format: int32 */
            filePages: number;
            /** Format: int32 */
            filesPerUpload: number;
            /** Format: int64 */
            idleSeconds: number;
            /** Format: int32 */
            parallelUploads: number;
            /** Format: int64 */
            totalSeconds: number;
            /** Format: int64 */
            warningSeconds: number;
        };
        /** @enum {string} */
        ReadingState: "RECEIVING" | "STORED" | "READING" | "SPLIT_REVIEW" | "READ" | "FAILED" | "BLOCKED";
        /** @enum {string} */
        Role: "corpus-editor" | "operator";
        SessionView: {
            current: boolean;
            deviceType: components["schemas"]["DeviceType"];
            id: components["schemas"]["UUID"];
            idleEndsAt: components["schemas"]["Instant"];
            lastActiveAt: components["schemas"]["Instant"];
            startedAt: components["schemas"]["Instant"];
            totalEndsAt: components["schemas"]["Instant"];
        };
        StartCheck: {
            methodId?: components["schemas"]["UUID"];
            methodKind: components["schemas"]["MethodKind"];
            purpose: components["schemas"]["CheckPurpose"];
        };
        /** @enum {string} */
        Statement: "FOUND" | "IMPORTED" | "INVALID";
        /** Format: uuid */
        UUID: string;
        UploadView: {
            createdAt: components["schemas"]["Instant"];
            documentIds: string[];
            id: components["schemas"]["UUID"];
            mediaType: string;
            name: string;
            /** Format: int32 */
            pageCount?: number;
            problem?: string;
            readingState: components["schemas"]["ReadingState"];
            /** Format: int64 */
            sizeBytes: number;
            statement?: components["schemas"]["Statement"];
            unreadablePages?: number[];
            /** Format: int32 */
            version: number;
        };
        UserActivity: Record<string, never>;
        VaultChange: {
            jurisdiction?: string | null;
            name?: string | null;
            persons?: components["schemas"]["Person"][] | null;
            /** Format: int32 */
            version: number;
        };
        /** @enum {string} */
        VaultState: "SETUP" | "ACTIVE" | "CLOSING";
        VaultView: {
            contentDamaged?: boolean;
            id: components["schemas"]["UUID"];
            jurisdiction?: string;
            keyChange?: components["schemas"]["KeyChangeView"];
            methods: components["schemas"]["MethodView"][];
            name?: string;
            persons?: components["schemas"]["Person"][];
            state: components["schemas"]["VaultState"];
            /** Format: int32 */
            version: number;
        };
        /** @enum {string} */
        YearSupport: "FULL" | "ARCHIVE_ONLY" | "NOT_SUPPORTED";
    };
    responses: never;
    parameters: never;
    requestBodies: never;
    headers: never;
    pathItems: never;
}
export type AccountChange = components['schemas']['AccountChange'];
export type AccountDeletion = components['schemas']['AccountDeletion'];
export type AccountDeletionState = components['schemas']['AccountDeletionState'];
export type AccountState = components['schemas']['AccountState'];
export type AccountView = components['schemas']['AccountView'];
export type AppState = components['schemas']['AppState'];
export type ChangeItem = components['schemas']['ChangeItem'];
export type ChangeKind = components['schemas']['ChangeKind'];
export type Changes = components['schemas']['Changes'];
export type CheckPurpose = components['schemas']['CheckPurpose'];
export type CheckState = components['schemas']['CheckState'];
export type CheckView = components['schemas']['CheckView'];
export type DeviceType = components['schemas']['DeviceType'];
export type FilingChange = components['schemas']['FilingChange'];
export type FilingState = components['schemas']['FilingState'];
export type FilingView = components['schemas']['FilingView'];
export type FrozenCopy = components['schemas']['FrozenCopy'];
export type Instant = components['schemas']['Instant'];
export type ItemsPeriodView = components['schemas']['ItemsPeriodView'];
export type ItemsProviderView = components['schemas']['ItemsProviderView'];
export type ItemsSessionView = components['schemas']['ItemsSessionView'];
export type KeyChangeKind = components['schemas']['KeyChangeKind'];
export type KeyChangeState = components['schemas']['KeyChangeState'];
export type KeyChangeView = components['schemas']['KeyChangeView'];
export type Language = components['schemas']['Language'];
export type LocalDate = components['schemas']['LocalDate'];
export type LockRequest = components['schemas']['LockRequest'];
export type LockScope = components['schemas']['LockScope'];
export type Me = components['schemas']['Me'];
export type MethodChange = components['schemas']['MethodChange'];
export type MethodKind = components['schemas']['MethodKind'];
export type MethodState = components['schemas']['MethodState'];
export type MethodView = components['schemas']['MethodView'];
export type ModelGroup = components['schemas']['ModelGroup'];
export type Money = components['schemas']['Money'];
export type NewAccountDeletion = components['schemas']['NewAccountDeletion'];
export type NewFiling = components['schemas']['NewFiling'];
export type NewMethod = components['schemas']['NewMethod'];
export type NewPeriod = components['schemas']['NewPeriod'];
export type NewUpload = components['schemas']['NewUpload'];
export type NewVault = components['schemas']['NewVault'];
export type OwnEntry = components['schemas']['OwnEntry'];
export type PeriodFiling = components['schemas']['PeriodFiling'];
export type PeriodView = components['schemas']['PeriodView'];
export type Person = components['schemas']['Person'];
export type PersonRole = components['schemas']['PersonRole'];
export type ProviderView = components['schemas']['ProviderView'];
export type PublicConfig = components['schemas']['PublicConfig'];
export type PublicLimits = components['schemas']['PublicLimits'];
export type ReadingState = components['schemas']['ReadingState'];
export type Role = components['schemas']['Role'];
export type SessionView = components['schemas']['SessionView'];
export type StartCheck = components['schemas']['StartCheck'];
export type Statement = components['schemas']['Statement'];
export type UUID = components['schemas']['UUID'];
export type UploadView = components['schemas']['UploadView'];
export type UserActivity = components['schemas']['UserActivity'];
export type VaultChange = components['schemas']['VaultChange'];
export type VaultState = components['schemas']['VaultState'];
export type VaultView = components['schemas']['VaultView'];
export type YearSupport = components['schemas']['YearSupport'];
export type $defs = Record<string, never>;
export interface operations {
    accountGet: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["AccountView"];
                };
            };
        };
    };
    accountChange: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["AccountChange"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["AccountView"];
                };
            };
        };
    };
    accountDelete: {
        parameters: {
            query?: never;
            header?: {
                /** @description A passed check. With it, the deletion does not wait */
                "X-Docvault-Check"?: components["schemas"]["UUID"];
            };
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["NewAccountDeletion"];
            };
        };
        responses: {
            /** @description Accepted */
            202: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["AccountView"];
                };
            };
        };
    };
    accountDeletionCancel: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["AccountView"];
                };
            };
        };
    };
    aiProviderList: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ItemsProviderView"];
                };
            };
        };
    };
    loginCallback: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The browser opens another page */
            302: {
                headers: {
                    [name: string]: unknown;
                };
                content?: never;
            };
        };
    };
    loginStart: {
        parameters: {
            query?: {
                prompt?: "login";
                ui_locales?: "de" | "en";
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description The browser opens another page */
            302: {
                headers: {
                    [name: string]: unknown;
                };
                content?: never;
            };
        };
    };
    changesGet: {
        parameters: {
            query?: {
                after?: string;
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Changes"];
                };
            };
        };
    };
    filingGet: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                filingId: components["schemas"]["UUID"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["FilingView"];
                };
            };
        };
    };
    filingChange: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                filingId: components["schemas"]["UUID"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["FilingChange"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["FilingView"];
                };
            };
        };
    };
    meGet: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Me"];
                };
            };
        };
    };
    periodList: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ItemsPeriodView"];
                };
            };
        };
    };
    periodCreate: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["NewPeriod"];
            };
        };
        responses: {
            /** @description Created */
            201: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["PeriodView"];
                };
            };
        };
    };
    periodGet: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                periodId: components["schemas"]["UUID"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["PeriodView"];
                };
            };
        };
    };
    filingCreate: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                periodId: components["schemas"]["UUID"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["NewFiling"];
            };
        };
        responses: {
            /** @description Created */
            201: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["FilingView"];
                };
            };
        };
    };
    publicConfigGet: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["PublicConfig"];
                };
            };
        };
    };
    uploadCreate: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["NewUpload"];
            };
        };
        responses: {
            /** @description Created */
            201: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["UploadView"];
                };
            };
        };
    };
    uploadContentSend: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                uploadId: components["schemas"]["UUID"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/octet-stream": string;
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["UploadView"];
                };
            };
        };
    };
    vaultGet: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["VaultView"];
                };
            };
        };
    };
    vaultCreate: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["NewVault"];
            };
        };
        responses: {
            /** @description Created */
            201: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["VaultView"];
                };
            };
        };
    };
    vaultChange: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["VaultChange"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["VaultView"];
                };
            };
        };
    };
    sessionKeepOpen: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["UserActivity"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Me"];
                };
            };
        };
    };
    checkStart: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["StartCheck"];
            };
        };
        responses: {
            /** @description Created */
            201: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["CheckView"];
                };
            };
        };
    };
    checkUnlockKeySend: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                checkId: components["schemas"]["UUID"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/octet-stream": string;
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["CheckView"];
                };
            };
        };
    };
    vaultLock: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["LockRequest"];
            };
        };
        responses: {
            /** @description No Content */
            204: {
                headers: {
                    [name: string]: unknown;
                };
                content?: never;
            };
        };
    };
    methodAdd: {
        parameters: {
            query?: never;
            header?: {
                /** @description A passed check. Needed when an enrolled method goes away */
                "X-Docvault-Check"?: components["schemas"]["UUID"];
            };
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["NewMethod"];
            };
        };
        responses: {
            /** @description Created */
            201: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["MethodView"];
                };
            };
        };
    };
    methodChange: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                methodId: components["schemas"]["UUID"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["MethodChange"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["MethodView"];
                };
            };
        };
    };
    sessionList: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ItemsSessionView"];
                };
            };
        };
    };
    sessionEnd: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                sessionId: components["schemas"]["UUID"];
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description No Content */
            204: {
                headers: {
                    [name: string]: unknown;
                };
                content?: never;
            };
        };
    };
}
