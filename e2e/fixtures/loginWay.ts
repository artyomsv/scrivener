/**
 * The pages that go to the login page now. Firefox reports the first files of the login page while the
 * tab still has the address of the page before it. Without a navigation to the login service on its way,
 * the same request is a finding, in Firefox too.
 */
export class LoginWay<Tab extends object> {
  readonly #onWay = new WeakSet<Tab>();
  readonly #login: string;

  constructor(login: string) {
    this.#login = login;
  }

  /** The tab asks for a new page. A redirect asks again. */
  starts(tab: Tab, origin: string): void {
    if (origin === this.#login) this.#onWay.add(tab);
    else this.#onWay.delete(tab);
  }

  /** The new page is in the tab, or it did not come. */
  ends(tab: Tab): void {
    this.#onWay.delete(tab);
  }

  isFile(tab: Tab, origin: string, browser: string): boolean {
    return (
      browser === "firefox" && origin === this.#login && this.#onWay.has(tab)
    );
  }
}
