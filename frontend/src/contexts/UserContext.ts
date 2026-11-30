import { createContext } from "react";

import type { UUID, UserResponse } from "../api/types";

export type UserState =
  | {
      status: "loading";
    }
  | {
      status: "error";
      message: string;
    }
  | {
      status: "ready";
      users: UserResponse[];
      activeUser: UserResponse;
    };

export interface UserContextValue {
  state: UserState;
  selectUser: (userId: UUID) => void;
  reload: () => void;
}

export const UserContext = createContext<UserContextValue | null>(null);
