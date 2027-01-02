import { ApiFault } from "../../api/apiError";
import { react } from "../../api/reactions";
import {
  dropDeletionEnd,
  keepDeletionEnd,
  readDeletionEnd,
} from "../../session/returnPath";
import { isLost, LOGIN_REQUIRED } from "./accountCalls";

/**
 * A deleted account has no login any more. If the answer to the request is lost, the next answer can be
 * "login_required", and it leads to the welcome page, which then knows nothing of the deletion. So this tab
 * notes before the request that its end is not known. The note goes when the service has answered "no".
 *
 * @param loginMark of the login that sends it
 * @param send has "ownCode", because the reaction to "login_required" must come after the note is right
 */
export async function withOpenEnd<Result>(
  loginMark: string | undefined,
  send: () => Promise<Result>,
): Promise<Result> {
  // An earlier request can have worked. A "no" to this one says nothing about it.
  const wasOpen = readDeletionEnd() !== null;
  keepDeletionEnd("UNKNOWN", loginMark);
  try {
    return await send();
  } catch (fault) {
    if (!wasOpen && !isLost(fault)) dropDeletionEnd();
    if (fault instanceof ApiFault && fault.code === LOGIN_REQUIRED) {
      react(fault);
    }
    throw fault;
  }
}
