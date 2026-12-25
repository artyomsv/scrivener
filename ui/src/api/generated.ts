// Made from openapi.json by "npm run api-types". Never change it by hand: a test makes it again
// (part 03, section 16).

export interface paths {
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
}
export type webhooks = Record<string, never>;
export interface components {
    schemas: {
        /** @enum {string} */
        AppState: "ANONYMOUS" | "NO_VAULT" | "SETUP" | "LOCKED" | "CLOSING";
        ItemsProviderView: {
            items: components["schemas"]["ProviderView"][];
        };
        /** @enum {string} */
        Language: "de" | "en";
        Me: {
            appState: components["schemas"]["AppState"];
            email?: string;
            language?: components["schemas"]["Language"];
            name?: string;
            roles: components["schemas"]["Role"][];
            version: string;
        };
        ModelGroup: {
            id: string;
            name: string;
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
        Role: "corpus-editor" | "operator";
    };
    responses: never;
    parameters: never;
    requestBodies: never;
    headers: never;
    pathItems: never;
}
export type AppState = components['schemas']['AppState'];
export type ItemsProviderView = components['schemas']['ItemsProviderView'];
export type Language = components['schemas']['Language'];
export type Me = components['schemas']['Me'];
export type ModelGroup = components['schemas']['ModelGroup'];
export type ProviderView = components['schemas']['ProviderView'];
export type PublicConfig = components['schemas']['PublicConfig'];
export type PublicLimits = components['schemas']['PublicLimits'];
export type Role = components['schemas']['Role'];
export type $defs = Record<string, never>;
export interface operations {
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
}
