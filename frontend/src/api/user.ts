import { get } from "./client";
import { isUserList } from "./responseValidation";

export function getUsers(signal?: AbortSignal) {
  return get("/api/users", isUserList, signal);
}
