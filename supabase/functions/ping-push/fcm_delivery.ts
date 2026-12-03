/** Small, dependency-free FCM response helpers shared by the Edge Function and tests. */
export function isRetryableFcmStatus(status: number): boolean {
  return status === 408 || status === 425 || status === 429 || status >= 500;
}

export function isUnregisteredFcmToken(status: number, body: string): boolean {
  return (status === 400 || status === 404) &&
    /UNREGISTERED|registration-token-not-registered/i.test(body);
}

export function fcmRetryDelayMs(attempt: number): number {
  return Math.min(250 * (2 ** Math.max(0, attempt)), 1_000);
}

export async function sendFcmWithRetry(
  send: () => Promise<Response>,
  maxAttempts = 3,
  pause: (milliseconds: number) => Promise<void> = (milliseconds) =>
    new Promise((resolve) => setTimeout(resolve, milliseconds)),
): Promise<Response> {
  for (let attempt = 0; attempt < maxAttempts; attempt++) {
    let response: Response;
    try {
      response = await send();
    } catch (error) {
      if (attempt === maxAttempts - 1) throw error;
      await pause(fcmRetryDelayMs(attempt));
      continue;
    }
    if (!isRetryableFcmStatus(response.status) || attempt === maxAttempts - 1) return response;
    await response.body?.cancel();
    await pause(fcmRetryDelayMs(attempt));
  }
  throw new Error("FCM delivery exhausted retry attempts");
}
