import type { CommandContext, ProblemDetail } from "./types";

export interface ApiResponse<T> {
  data: T;
  status: number;
  headers: Headers;
}

export class ApiError extends Error {
  readonly status: number;
  readonly problem: ProblemDetail | undefined;
  readonly retryAfter: string | null;

  constructor(
    status: number,
    problem: ProblemDetail | undefined,
    retryAfter: string | null,
  ) {
    super(problem?.detail ?? problem?.title ?? `HTTP ${status}`);

    this.name = "ApiError";
    this.status = status;
    this.problem = problem;
    this.retryAfter = retryAfter;
  }
}

export class NetworkError extends Error {}

export class InvalidResponseError extends Error {}

async function readProblemDetail(
  response: Response,
): Promise<ProblemDetail | undefined> {
  try {
    const value: unknown = await response.json();

    if (typeof value !== "object" || value === null || Array.isArray(value)) {
      return undefined;
    }

    const record = value as Record<string, unknown>;
    const problem: ProblemDetail = {};

    if (typeof record.type === "string") {
      problem.type = record.type;
    }

    if (typeof record.title === "string") {
      problem.title = record.title;
    }

    if (typeof record.status === "number") {
      problem.status = record.status;
    }

    if (typeof record.detail === "string") {
      problem.detail = record.detail;
    }

    if (typeof record.instance === "string") {
      problem.instance = record.instance;
    }

    return problem;
  } catch {
    return undefined;
  }
}

async function request<T>(
  path: string,
  options: RequestInit,
  validate: (data: unknown) => data is T,
): Promise<ApiResponse<T>> {
  const headers = new Headers(options.headers);

  headers.set("Accept", "application/json, application/problem+json");

  let response: Response;
  try {
    response = await fetch(path, { ...options, headers });
  } catch (cause) {
    if (options.signal?.aborted) throw cause;
    throw new NetworkError(undefined, { cause });
  }

  if (!response.ok) {
    const problem = await readProblemDetail(response);

    throw new ApiError(
      response.status,
      problem,
      response.headers.get("Retry-After"),
    );
  }

  let data: unknown;
  try {
    data = await response.json();
  } catch (cause) {
    if (options.signal?.aborted) throw cause;
    throw new InvalidResponseError(undefined, { cause });
  }
  if (!validate(data)) throw new InvalidResponseError();

  return {
    data,
    status: response.status,
    headers: response.headers,
  };
}

export function get<T>(
  path: string,
  validate: (data: unknown) => data is T,
  signal?: AbortSignal,
  headers?: HeadersInit,
): Promise<ApiResponse<T>> {
  return request<T>(path, {
    method: "GET",
    cache: "no-store",
    headers: headers ?? {},
    signal: signal ?? null,
  }, validate);
}

export function post<T>(
  path: string,
  validate: (data: unknown) => data is T,
  context: CommandContext,
  body?: unknown,
  signal?: AbortSignal,
): Promise<ApiResponse<T>> {
  const headers = new Headers();

  headers.set("X-Actor-Id", context.actorId);
  headers.set("Idempotency-Key", context.idempotencyKey);

  if (body !== undefined) {
    headers.set("Content-Type", "application/json");
  }

  return request<T>(path, {
    method: "POST",
    headers,
    body: body === undefined ? null : JSON.stringify(body),
    signal: signal ?? null,
  }, validate);
}
