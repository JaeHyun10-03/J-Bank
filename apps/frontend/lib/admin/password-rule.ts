export const PASSWORD_HINT = "12자 이상";

/** 서버의 규칙과 같다. 72바이트는 bcrypt가 읽는 길이의 한계다. */
export function passwordProblem(password: string): string | null {
  if (password.length < 12) return "12자 이상이어야 해요.";
  if (new TextEncoder().encode(password).length > 72) return "너무 길어요. 영문 72자, 한글 24자까지예요.";
  return null;
}
