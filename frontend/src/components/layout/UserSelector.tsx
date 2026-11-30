import type { UUID, UserResponse } from "../../api/types";

interface UserSelectorProps {
  users: UserResponse[];
  activeUser: UserResponse;
  onSelect: (userId: UUID) => void;
}

export function UserSelector({
  users,
  activeUser,
  onSelect,
}: UserSelectorProps) {
  return (
    <div className="user-selector">
      <div className="user-avatar" aria-hidden="true">
        {activeUser.displayName.charAt(0).toUpperCase()}
      </div>

      <div className="user-selector-content">
        <label htmlFor="active-user">Participante ativo</label>

        <select
          id="active-user"
          value={activeUser.id}
          onChange={(event) => onSelect(event.target.value)}
        >
          {users.map((user) => (
            <option key={user.id} value={user.id}>
              {user.displayName}
            </option>
          ))}
        </select>
      </div>
    </div>
  );
}
