import openapiTS, { astToString } from "openapi-typescript";

/** Both below src/api. */
export const API_FILE = "openapi.json";
export const TYPES_FILE = "generated.ts";

const HEAD = `// Made from ${API_FILE} by "npm run api-types". Never change it by hand: a test makes it again
// (part 03, section 16).

`;

/**
 * The text of generated.ts. The tool writes with the program interface of TypeScript 6: version 7 has
 * none that it can use.
 */
export async function apiTypes(openApi: string): Promise<string> {
  const types = await openapiTS(openApi, {
    // A page writes "Me" and not components["schemas"]["Me"].
    rootTypes: true,
    rootTypesNoSchemaPrefix: true,
    rootTypesKeepCasing: true,
  });
  return HEAD + astToString(types);
}
