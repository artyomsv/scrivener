// Writes the types of the REST API (part 03, section 16).
//
//   npm run api-types
import { readFileSync, writeFileSync } from "node:fs";
import path from "node:path";
import { API_FILE, apiTypes, TYPES_FILE } from "./apiTypes.ts";

const folder = path.resolve(import.meta.dirname, "../src/api");
const openApi = readFileSync(path.join(folder, API_FILE), "utf8");
writeFileSync(path.join(folder, TYPES_FILE), await apiTypes(openApi));
