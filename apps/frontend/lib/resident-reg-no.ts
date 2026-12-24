/**
 * 가입 화면은 생년월일을 따로 묻지 않는다. 주민등록번호 앞 6자리(YYMMDD)와
 * 뒷자리 첫 숫자(성별·세기 코드)로 역산해 백엔드가 요구하는 birthDate를 채운다. 없는 날짜면 null이다.
 */
export function deriveBirthDate(ssnFront: string, ssnBack: string): string | null {
  if (!/^\d{6}$/.test(ssnFront) || !/^\d{7}$/.test(ssnBack)) return null;

  const century = { "1": 1900, "2": 1900, "3": 2000, "4": 2000 }[ssnBack[0]];
  if (!century) return null;

  const yy = Number(ssnFront.slice(0, 2));
  const mm = ssnFront.slice(2, 4);
  const dd = ssnFront.slice(4, 6);
  const birthDate = `${century + yy}-${mm}-${dd}`;
  // 2월 30일처럼 없는 날은 Date가 다음 달로 넘기므로 되돌려 비교하면 드러난다.
  const parsed = new Date(`${birthDate}T00:00:00Z`);
  if (Number.isNaN(parsed.getTime()) || parsed.toISOString().slice(0, 10) !== birthDate) return null;
  return birthDate;
}
