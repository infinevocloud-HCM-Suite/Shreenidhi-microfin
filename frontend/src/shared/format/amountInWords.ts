const ONES = [
  '',
  'one',
  'two',
  'three',
  'four',
  'five',
  'six',
  'seven',
  'eight',
  'nine',
  'ten',
  'eleven',
  'twelve',
  'thirteen',
  'fourteen',
  'fifteen',
  'sixteen',
  'seventeen',
  'eighteen',
  'nineteen',
] as const;

const TENS = [
  '',
  '',
  'twenty',
  'thirty',
  'forty',
  'fifty',
  'sixty',
  'seventy',
  'eighty',
  'ninety',
] as const;

function twoDigitsToWords(n: number): string {
  if (n === 0) return '';
  if (n < 20) return ONES[n];
  const t = Math.floor(n / 10);
  const o = n % 10;
  return o === 0 ? TENS[t] : `${TENS[t]}-${ONES[o]}`;
}

function threeDigitsToWords(n: number): string {
  if (n === 0) return '';
  const hundreds = Math.floor(n / 100);
  const rem = n % 100;
  const parts: string[] = [];
  if (hundreds > 0) {
    parts.push(`${ONES[hundreds]} hundred`);
  }
  if (rem > 0) {
    parts.push(twoDigitsToWords(rem));
  }
  return parts.join(' ');
}

function integerToIndianWords(num: number): string {
  if (num === 0) return 'zero';

  const parts: string[] = [];
  const crores = Math.floor(num / 10_000_000);
  let rem = num % 10_000_000;
  if (crores > 0) {
    parts.push(`${crores >= 100 ? integerToIndianWords(crores) : twoDigitsToWords(crores)} crore`);
  }

  const lakhs = Math.floor(rem / 100_000);
  rem %= 100_000;
  if (lakhs > 0) {
    parts.push(`${twoDigitsToWords(lakhs)} lakh`);
  }

  const thousands = Math.floor(rem / 1000);
  rem %= 1000;
  if (thousands > 0) {
    parts.push(`${twoDigitsToWords(thousands)} thousand`);
  }

  if (rem > 0) {
    parts.push(threeDigitsToWords(rem));
  }

  return parts.join(' ');
}

function splitRupeesAndPaise(value: number | string): { rupees: number; paise: number } | null {
  if (typeof value === 'number') {
    if (!Number.isFinite(value) || value < 0) return null;
    const totalPaise = Math.round(value * 100);
    return {
      rupees: Math.floor(totalPaise / 100),
      paise: totalPaise % 100,
    };
  }
  const trimmed = value.trim().replace(/,/g, '');
  if (!/^\d+(\.\d+)?$/.test(trimmed)) return null;
  const [intPart, fracPart = ''] = trimmed.split('.');
  const rupees = Number(intPart);
  const paise = Number(fracPart.padEnd(2, '0').slice(0, 2));
  if (!Number.isFinite(rupees) || !Number.isFinite(paise)) return null;
  return { rupees, paise };
}

export function amountInWords(value: number | string | null | undefined): string {
  if (value === null || value === undefined) return '';
  const parsed = splitRupeesAndPaise(value);
  if (!parsed) return '';

  const { rupees, paise } = parsed;
  const rupeeWord = rupees === 1 ? 'rupee' : 'rupees';
  const rupeePart = `${integerToIndianWords(rupees)} ${rupeeWord}`;

  let sentence: string;
  if (paise > 0) {
    const paisaWord = paise === 1 ? 'paisa' : 'paise';
    sentence = `${rupeePart} and ${twoDigitsToWords(paise)} ${paisaWord} only`;
  } else {
    sentence = `${rupeePart} only`;
  }

  return sentence.charAt(0).toUpperCase() + sentence.slice(1);
}
