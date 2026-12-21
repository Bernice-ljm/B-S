import { csrfHeaders, http } from "./http";

export interface DelegationCandidate {
  userId: number;
  username: string;
  fullName: string;
}
export interface ApprovalDelegation {
  id: number;
  delegatorId: number;
  delegateId: number;
  departmentId: number;
  startsAt: string;
  endsAt: string;
  status: string;
  reason: string;
  revokedReason: string | null;
  createdAt: string;
  revokedAt: string | null;
}
export const delegationCandidates = () =>
  http
    .get<DelegationCandidate[]>("/workflow/delegations/candidates")
    .then((r) => r.data);
export const listDelegations = () =>
  http.get<ApprovalDelegation[]>("/workflow/delegations").then((r) => r.data);
export const createDelegation = async (body: {
  delegateId: number;
  startsAt: string;
  endsAt: string;
  reason: string;
}) =>
  http
    .post<ApprovalDelegation>("/workflow/delegations", body, {
      headers: await csrfHeaders(),
    })
    .then((r) => r.data);
export const revokeDelegation = async (id: number, reason: string) =>
  http
    .post<ApprovalDelegation>(
      `/workflow/delegations/${id}/revoke`,
      { reason },
      { headers: await csrfHeaders() },
    )
    .then((r) => r.data);
