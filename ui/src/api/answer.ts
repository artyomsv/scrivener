import type { Method } from "./apiError";
import type { paths } from "./generated";

type GoodStatus = 200 | 201 | 202 | 204;

/** One answer of the OpenAPI file. A file or a picture has no type here: apiFetch reads only JSON. */
type Body<Response> = Response extends {
  content: { "application/json": infer Json };
}
  ? Json
  : Response extends { content: object }
    ? unknown
    : undefined;

/** From all answers of one operation. Only the good ones: apiFetch throws the others. */
export type GoodAnswer<Responses> = [keyof Responses & GoodStatus] extends [
  never,
]
  ? unknown
  : Body<Responses[keyof Responses & GoodStatus]>;

/** What a call gives, from the generated types. "unknown" as long as the server has no such path. */
export type Answer<
  Path extends string,
  Name extends Method,
> = Path extends keyof paths
  ? paths[Path] extends Record<Lowercase<Name>, { responses: infer Responses }>
    ? GoodAnswer<Responses>
    : unknown
  : unknown;
