const categories = [
  'Electronics',
  'Phone',
  'Laptop',
  'Headphones',
  'Wallet',
  'Bag',
  'Keys',
  'Documents',
  'Student ID',
  'Pet',
  'Clothing',
  'Accessories',
  'Others',
];

const STOP_WORDS = new Set([
  'the', 'and', 'with', 'found', 'lost', 'near', 'at', 'my', 'in', 'a', 'an', 'it',
]);

const normalize = (s) =>
  String(s || '')
    .toLowerCase()
    .normalize('NFD')
    .replace(/\p{M}/gu, '')
    .replace(/đ/g, 'd');

const tokens = (s) =>
  new Set(
    normalize(s)
      .split(/[^a-z0-9]+/)
      .filter((x) => x.length > 1 && !STOP_WORDS.has(x)),
  );

function textSimilarity(a, b) {
  const x = tokens(a);
  const y = tokens(b);
  if (!x.size || !y.size) return 0;
  const intersection = [...x].filter((v) => y.has(v)).length;
  const union = new Set([...x, ...y]).size;
  return Math.round((intersection * 100) / union);
}

function distance(a, b) {
  const rad = (x) => (x * Math.PI) / 180;
  const x =
    Math.sin(rad(b.latitude - a.latitude) / 2) ** 2 +
    Math.cos(rad(a.latitude)) *
      Math.cos(rad(b.latitude)) *
      Math.sin(rad(b.longitude - a.longitude) / 2) ** 2;
  return 12742 * Math.atan2(Math.sqrt(Math.min(1, Math.max(0, x))), Math.sqrt(Math.min(1, Math.max(0, 1 - x))));
}

const same = (a, b) =>
  !a || !b ? null : normalize(a.trim()) === normalize(b.trim()) ? 100 : 0;

/**
 * Computes weighted match score across structured metadata, lexical overlap,
 * optional semantic vector similarity (0..100), and optional image similarity (0..100).
 */
function score(a, b, image = null, semantic = null) {
  const breakdown = {
    category: a.category === b.category ? 100 : 0,
    brand: same(a.brand, b.brand),
    color: same(a.color, b.color),
    text: textSimilarity(`${a.title} ${a.description}`, `${b.title} ${b.description}`),
    location: Math.max(0, Math.round(100 * (1 - distance(a, b) / 10))),
    time: Math.max(
      0,
      Math.round(100 * (1 - Math.abs(a.lostOrFoundDate - b.lostOrFoundDate) / 1_209_600_000)),
    ),
    image: Number.isInteger(image) && image >= 0 && image <= 100 ? image : null,
    semantic: Number.isInteger(semantic) && semantic >= 0 && semantic <= 100 ? semantic : null,
  };

  const weights = {
    category: 20,
    brand: 10,
    color: 10,
    text: 15,
    semantic: 15,
    location: 12,
    time: 8,
    image: 10,
  };

  let total = 0;
  let weight = 0;
  for (const [key, w] of Object.entries(weights)) {
    if (breakdown[key] !== null) {
      total += breakdown[key] * w;
      weight += w;
    }
  }
  return { score: Math.round(total / weight), breakdown };
}

function matchItems(items, now = Date.now()) {
  const eligible = items.filter(
    (x) => x.matchEnabled && ['ACTIVE', 'MATCHED'].includes(x.status),
  );
  const result = [];
  for (const lost of eligible.filter((x) => x.type === 'LOST')) {
    for (const found of eligible.filter((x) => x.type === 'FOUND')) {
      if (
        lost.ownerId === found.ownerId ||
        lost.category !== found.category ||
        found.lostOrFoundDate < lost.lostOrFoundDate - 86_400_000
      ) {
        continue;
      }
      const calculated = score(lost, found);
      if (calculated.score >= 60) {
        result.push({
          id: `${lost.id}_${found.id}`,
          lostId: lost.id,
          foundId: found.id,
          ...calculated,
          createdAt: now,
          participantIds: [lost.ownerId, found.ownerId],
        });
      }
    }
  }
  return result.sort((a, b) => b.score - a.score);
}

function validateReport(a, now = Date.now()) {
  const str = (key, min, max) =>
    typeof a[key] === 'string' && a[key].trim().length >= min && a[key].length <= max;
  if (
    !['LOST', 'FOUND'].includes(a.type) ||
    !str('title', 3, 100) ||
    !str('description', 10, 2000) ||
    !categories.includes(a.category)
  ) {
    throw Error('Invalid report title, description or category.');
  }
  if (
    !str('brand', 0, 80) ||
    !str('color', 0, 60) ||
    !str('privateDetails', 0, 1000) ||
    !str('reward', 0, 120) ||
    !str('locationName', 2, 150)
  ) {
    throw Error('Invalid report fields.');
  }
  if (
    !Number.isFinite(a.latitude) ||
    Math.abs(a.latitude) > 90 ||
    !Number.isFinite(a.longitude) ||
    Math.abs(a.longitude) > 180
  ) {
    throw Error('Invalid coordinates.');
  }
  if (!Number.isFinite(a.date) || a.date <= 0 || a.date > now + 300_000) {
    throw Error('Invalid report date.');
  }
  if (!Array.isArray(a.images) || a.images.length > 5) {
    throw Error('Choose at most five photos.');
  }
}

function returnTransition(claim, uid) {
  if (!claim.participantIds.includes(uid)) {
    throw Error('Only participants can confirm a return.');
  }
  if (claim.status === 'COMPLETED') return { claim, completedNow: false };
  if (claim.status !== 'APPROVED') throw Error('Approve the claim first.');
  if (uid === claim.finderId) {
    return { claim: { ...claim, finderConfirmed: true }, completedNow: false };
  }
  if (!claim.finderConfirmed) throw Error('Wait for the finder to confirm handover.');
  return {
    claim: { ...claim, ownerConfirmed: true, status: 'COMPLETED' },
    completedNow: true,
  };
}

export default {
  categories,
  normalize,
  tokens,
  textSimilarity,
  distance,
  score,
  matchItems,
  validateReport,
  returnTransition,
};
