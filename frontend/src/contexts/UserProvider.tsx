import { useEffect, useState } from "react";

import type { ReactNode } from "react";
import type { UUID } from "../api/types";
import type { UserState } from "./UserContext";

import { apiErrorMessage } from "../api/errors";
import { getUsers } from "../api/user";
import { UserContext } from "./UserContext";

interface UserProviderProps {
  children: ReactNode;
}

export function UserProvider({ children }: UserProviderProps) {
  const [state, setState] = useState<UserState>({
    status: "loading",
  });

  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    const controller = new AbortController();

    async function loadUsers() {
      try {
        const { data: users } = await getUsers(controller.signal);

        if (controller.signal.aborted) {
          return;
        }

        if (users.length === 0) {
          setState({
            status: "error",
            message: "Nenhum participante de demonstração encontrado.",
          });

          return;
        }

        setState({
          status: "ready",
          users,
          activeUser: users[0],
        });
      } catch (error) {
        if (controller.signal.aborted) {
          return;
        }

        setState({
          status: "error",
          message: apiErrorMessage(error),
        });
      }
    }

    void loadUsers();

    return () => controller.abort();
  }, [attempt]);

  function selectUser(userId: UUID) {
    setState((current) => {
      if (current.status !== "ready") {
        return current;
      }

      const user = current.users.find((item) => item.id === userId);

      if (!user) {
        return current;
      }

      return {
        ...current,
        activeUser: user,
      };
    });
  }

  function reload() {
    setState({ status: "loading" });
    setAttempt((current) => current + 1);
  }

  return (
    <UserContext.Provider
      value={{
        state,
        selectUser,
        reload,
      }}
    >
      {children}
    </UserContext.Provider>
  );
}
