import { expectTypeOf, it } from "vitest";
import type { Answer, GoodAnswer } from "./answer";
import { apiFetch } from "./apiFetch";
import type { Me, PublicConfig } from "./generated";

// "npm run typecheck" checks these lines. Nothing here calls the server.

it("a call gives the type that the OpenAPI file names", () => {
  const readMe = () => apiFetch("/api/me", { userAction: false });
  expectTypeOf(readMe).returns.resolves.toEqualTypeOf<Me>();

  const readConfig = () =>
    apiFetch("/api/public-config", { method: "GET", userAction: false });
  expectTypeOf(readConfig).returns.resolves.toEqualTypeOf<PublicConfig>();
});

it("a path or a method that the file does not have gives no type", () => {
  expectTypeOf<Answer<"/api/test", "GET">>().toBeUnknown();
  expectTypeOf<Answer<"/api/me", "POST">>().toBeUnknown();
  expectTypeOf<Answer<"/api/auth/login", "GET">>().toBeUnknown();
});

it("only the good answers count, and an answer without a body is undefined", () => {
  interface Json<Type> {
    content: { "application/json": Type };
  }
  interface Empty {
    content?: never;
  }
  interface Picture {
    content: { "image/webp": string };
  }
  expectTypeOf<
    GoodAnswer<{ 201: Json<Me>; 400: Json<string> }>
  >().toEqualTypeOf<Me>();
  expectTypeOf<GoodAnswer<{ 200: Json<Me>; 204: Empty }>>().toEqualTypeOf<
    Me | undefined
  >();
  expectTypeOf<GoodAnswer<{ 204: Empty }>>().toBeUndefined();
  expectTypeOf<GoodAnswer<{ 200: Picture }>>().toBeUnknown();
});
