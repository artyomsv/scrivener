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
    "/api/documents/query": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post: operations["documentQuery"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/documents/{documentId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["documentGet"];
        put?: never;
        post?: never;
        delete: operations["documentDelete"];
        options?: never;
        head?: never;
        patch: operations["documentChange"];
        trace?: never;
    };
    "/api/documents/{documentId}/content": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["documentContentGet"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/exports": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post: operations["exportCreate"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/exports/{exportId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["exportGet"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/exports/{exportId}/parts/{part}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["exportPartGet"];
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
        get: operations["uploadList"];
        put?: never;
        post: operations["uploadCreate"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/uploads/{uploadId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["uploadGet"];
        put?: never;
        post?: never;
        delete: operations["uploadDelete"];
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
        AttributeViewInteger: {
            differs?: components["schemas"]["DifferenceViewInteger"];
            place?: components["schemas"]["Place"];
            state: components["schemas"]["ValueState"];
            /** Format: int32 */
            value?: number;
        };
        AttributeViewLocalDate: {
            differs?: components["schemas"]["DifferenceViewLocalDate"];
            place?: components["schemas"]["Place"];
            state: components["schemas"]["ValueState"];
            value?: components["schemas"]["LocalDate"];
        };
        AttributeViewString: {
            differs?: components["schemas"]["DifferenceViewString"];
            place?: components["schemas"]["Place"];
            state: components["schemas"]["ValueState"];
            value?: string;
        };
        AttributeViewUUID: {
            differs?: components["schemas"]["DifferenceViewUUID"];
            place?: components["schemas"]["Place"];
            state: components["schemas"]["ValueState"];
            value?: components["schemas"]["UUID"];
        };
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
        DifferenceViewInteger: {
            place?: components["schemas"]["Place"];
            /** Format: int32 */
            value: number;
        };
        DifferenceViewLocalDate: {
            place?: components["schemas"]["Place"];
            value: components["schemas"]["LocalDate"];
        };
        DifferenceViewString: {
            place?: components["schemas"]["Place"];
            value: string;
        };
        DifferenceViewUUID: {
            place?: components["schemas"]["Place"];
            value: components["schemas"]["UUID"];
        };
        DocumentChange: {
            name: string;
            /** Format: int32 */
            version: number;
        };
        DocumentQuery: {
            filter?: {
                [key: string]: unknown;
            };
            /** Format: int64 */
            limit?: number;
            /** Format: int64 */
            offset?: number;
            sort?: components["schemas"]["DocumentSort"];
            withCounts?: boolean;
        };
        DocumentSort: {
            by?: components["schemas"]["DocumentSortBy"];
            direction?: components["schemas"]["SortDirection"];
        };
        /** @enum {string} */
        DocumentSortBy: "UPLOADED" | "NAME" | "YEAR" | "TYPE" | "ISSUER" | "REVIEW_STATE";
        DocumentView: {
            contentDamaged?: boolean;
            createdAt: components["schemas"]["Instant"];
            documentDate?: components["schemas"]["AttributeViewLocalDate"];
            duplicate?: components["schemas"]["DuplicateView"];
            /** Format: int32 */
            firstPage?: number;
            id: components["schemas"]["UUID"];
            issuer?: components["schemas"]["AttributeViewString"];
            /** Format: int32 */
            lastPage?: number;
            mediaType?: string;
            name?: string;
            oldKeyMissing?: boolean;
            person?: components["schemas"]["AttributeViewUUID"];
            personText?: string;
            readingState?: components["schemas"]["ReadingState"];
            sharesUpload?: boolean;
            /** Format: int64 */
            sizeBytes?: number;
            type?: components["schemas"]["AttributeViewString"];
            uploadId?: components["schemas"]["UUID"];
            /** Format: int32 */
            version: number;
            year?: components["schemas"]["AttributeViewInteger"];
        };
        /** @enum {string} */
        DuplicateDecision: "SAME" | "DIFFERENT";
        /** @enum {string} */
        DuplicateKind: "SAME_FILE" | "SAME_PAPER";
        DuplicateView: {
            decision?: components["schemas"]["DuplicateDecision"];
            kind: components["schemas"]["DuplicateKind"];
            otherDocumentId: components["schemas"]["UUID"];
        };
        ExportPart: {
            /** Format: int64 */
            approxBytes: number;
            /** Format: int32 */
            number: number;
        };
        ExportState: {
            partRunning: boolean;
        };
        ExportView: {
            endsAt: components["schemas"]["Instant"];
            id: components["schemas"]["UUID"];
            parts: components["schemas"]["ExportPart"][];
        };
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
            loginEndsAt?: components["schemas"]["Instant"];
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
            afterRestore?: components["schemas"]["RestoredUse"];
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
        NewExport: Record<string, never>;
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
        PageDocumentView: {
            items: components["schemas"]["DocumentView"][];
            /** Format: int32 */
            limit: number;
            /** Format: int32 */
            offset: number;
            /** Format: int64 */
            total: number;
        };
        PageUploadView: {
            items: components["schemas"]["UploadView"][];
            /** Format: int32 */
            limit: number;
            /** Format: int32 */
            offset: number;
            /** Format: int64 */
            total: number;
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
        Place: {
            box: number[];
            /** Format: int32 */
            page: number;
        };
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
        RestoredUse: "REFUSED" | "PERMITTED";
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
        /** @enum {string} */
        SortDirection: "ASC" | "DESC";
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
            contentDamaged?: boolean;
            createdAt: components["schemas"]["Instant"];
            documentIds: string[];
            id: components["schemas"]["UUID"];
            mediaType?: string;
            name?: string;
            oldKeyMissing?: boolean;
            /** Format: int32 */
            pageCount?: number;
            problem?: string;
            readingState?: components["schemas"]["ReadingState"];
            /** Format: int64 */
            sizeBytes?: number;
            statement?: components["schemas"]["Statement"];
            unreadablePages?: number[];
            /** Format: int32 */
            version: number;
        };
        UserActivity: Record<string, never>;
        /** @enum {string} */
        ValueState: "MACHINE" | "UNCLEAR" | "CALCULATED" | "CHECKED";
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
export type AttributeViewInteger = components['schemas']['AttributeViewInteger'];
export type AttributeViewLocalDate = components['schemas']['AttributeViewLocalDate'];
export type AttributeViewString = components['schemas']['AttributeViewString'];
export type AttributeViewUUID = components['schemas']['AttributeViewUUID'];
export type ChangeItem = components['schemas']['ChangeItem'];
export type ChangeKind = components['schemas']['ChangeKind'];
export type Changes = components['schemas']['Changes'];
export type CheckPurpose = components['schemas']['CheckPurpose'];
export type CheckState = components['schemas']['CheckState'];
export type CheckView = components['schemas']['CheckView'];
export type DeviceType = components['schemas']['DeviceType'];
export type DifferenceViewInteger = components['schemas']['DifferenceViewInteger'];
export type DifferenceViewLocalDate = components['schemas']['DifferenceViewLocalDate'];
export type DifferenceViewString = components['schemas']['DifferenceViewString'];
export type DifferenceViewUUID = components['schemas']['DifferenceViewUUID'];
export type DocumentChange = components['schemas']['DocumentChange'];
export type DocumentQuery = components['schemas']['DocumentQuery'];
export type DocumentSort = components['schemas']['DocumentSort'];
export type DocumentSortBy = components['schemas']['DocumentSortBy'];
export type DocumentView = components['schemas']['DocumentView'];
export type DuplicateDecision = components['schemas']['DuplicateDecision'];
export type DuplicateKind = components['schemas']['DuplicateKind'];
export type DuplicateView = components['schemas']['DuplicateView'];
export type ExportPart = components['schemas']['ExportPart'];
export type ExportState = components['schemas']['ExportState'];
export type ExportView = components['schemas']['ExportView'];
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
export type NewExport = components['schemas']['NewExport'];
export type NewFiling = components['schemas']['NewFiling'];
export type NewMethod = components['schemas']['NewMethod'];
export type NewPeriod = components['schemas']['NewPeriod'];
export type NewUpload = components['schemas']['NewUpload'];
export type NewVault = components['schemas']['NewVault'];
export type OwnEntry = components['schemas']['OwnEntry'];
export type PageDocumentView = components['schemas']['PageDocumentView'];
export type PageUploadView = components['schemas']['PageUploadView'];
export type PeriodFiling = components['schemas']['PeriodFiling'];
export type PeriodView = components['schemas']['PeriodView'];
export type Person = components['schemas']['Person'];
export type PersonRole = components['schemas']['PersonRole'];
export type Place = components['schemas']['Place'];
export type ProviderView = components['schemas']['ProviderView'];
export type PublicConfig = components['schemas']['PublicConfig'];
export type PublicLimits = components['schemas']['PublicLimits'];
export type ReadingState = components['schemas']['ReadingState'];
export type RestoredUse = components['schemas']['RestoredUse'];
export type Role = components['schemas']['Role'];
export type SessionView = components['schemas']['SessionView'];
export type SortDirection = components['schemas']['SortDirection'];
export type StartCheck = components['schemas']['StartCheck'];
export type Statement = components['schemas']['Statement'];
export type UUID = components['schemas']['UUID'];
export type UploadView = components['schemas']['UploadView'];
export type UserActivity = components['schemas']['UserActivity'];
export type ValueState = components['schemas']['ValueState'];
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
    documentQuery: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["DocumentQuery"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["PageDocumentView"];
                };
            };
        };
    };
    documentGet: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                documentId: components["schemas"]["UUID"];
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
                    "application/json": components["schemas"]["DocumentView"];
                };
            };
        };
    };
    documentDelete: {
        parameters: {
            query: {
                confirm?: string;
                last: string;
                version: string;
            };
            header?: never;
            path: {
                documentId: components["schemas"]["UUID"];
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
    documentChange: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                documentId: components["schemas"]["UUID"];
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["DocumentChange"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["DocumentView"];
                };
            };
        };
    };
    documentContentGet: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                documentId: components["schemas"]["UUID"];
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
                    "application/octet-stream": string;
                };
            };
        };
    };
    exportCreate: {
        parameters: {
            query?: never;
            header: {
                /** @description A passed check */
                "X-Docvault-Check": components["schemas"]["UUID"];
            };
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["NewExport"];
            };
        };
        responses: {
            /** @description Created */
            201: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ExportView"];
                };
            };
        };
    };
    exportGet: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                exportId: components["schemas"]["UUID"];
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
                    "application/json": components["schemas"]["ExportState"];
                };
            };
        };
    };
    exportPartGet: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                exportId: components["schemas"]["UUID"];
                part: number;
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
                    "application/zip": string;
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
    uploadList: {
        parameters: {
            query?: {
                limit?: string;
                offset?: string;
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
                    "application/json": components["schemas"]["PageUploadView"];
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
    uploadGet: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                uploadId: components["schemas"]["UUID"];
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
                    "application/json": components["schemas"]["UploadView"];
                };
            };
        };
    };
    uploadDelete: {
        parameters: {
            query: {
                confirm?: string;
                documents: string;
                version: string;
            };
            header?: never;
            path: {
                uploadId: components["schemas"]["UUID"];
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
