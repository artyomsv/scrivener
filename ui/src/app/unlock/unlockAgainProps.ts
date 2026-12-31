// In a file of its own: the start of the app needs only these shapes, and not the form with its texts.

/** "OFF": no other code can help now, so there is no field. */
export type UnlockFormState = "READY" | "BUSY" | "OFF";

export interface UnlockAgainProps {
  /** "appName" of GET /api/public-config. */
  appName: string;
  /** The button of the dialog names it. */
  formId: string;
  onState: (state: UnlockFormState) => void;
  /**
   * The vault is open again, and the page has the ends of the new session if the service told them.
   *
   * @param loginEnd UTC. The login ends the new session then, so the next unlock cannot give more time
   */
  onDone: (loginEnd: string | undefined) => void;
}
