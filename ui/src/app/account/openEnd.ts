import { ApiFault } from "../../api/apiError";
import { react } from "../../api/reactions";
import { keepDeletionEnd } from "../../session/returnPath";
import { LOGIN_REQUIRED } from "./accountCalls";

/**
 * A deleted account has no login any more. If the answer to the request is lost, the next answer can be
 * "login_required", and it leads to the welcome page, which then knows nothing of the deletion. So this tab
 * notes before the request that its end is not known. The note goes when the service has answered "no".
 *
 * @param send has "ownCode", because the reaction to "login_required" must come after the note is right
 */
export async function withOpenEnd<Result>(
  send: () => Promise<Result>,
): Promise<Result> {
  keepDeletionEnd("UNKNOWN");
  try {
    return await send();
  } catch (fault) {
    if (fault instanceof ApiFault && fault.code === LOGIN_REQUIRED) {
      react(fault);
    }
    throw fault;
  }
}
