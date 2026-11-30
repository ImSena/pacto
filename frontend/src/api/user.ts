import { get } from "./client";

import type { UserResponse } from "./types";

export function getUsers(signal?: AbortSignal) {
  return get<UserResponse[]>("/api/users", signal);
}
