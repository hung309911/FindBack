"""Bilingual Vietnamese/English text processing, PII scrubbing, and item chunking."""

from __future__ import annotations

import hashlib
import math
import re
import unicodedata

from .schemas import ItemDocument

STOP_WORDS = frozenset(
    {
        # English
        "the", "and", "with", "for", "from", "near", "at", "my", "in", "on", "of",
        "to", "a", "an", "it", "is", "was", "are", "this", "that", "have", "has",
        # Vietnamese (normalized)
        "toi", "minh", "em", "anh", "chi", "ban", "bi", "co", "mot", "cai", "chiec",
        "cua", "o", "tai", "gan", "trong", "va", "la", "duoc", "da", "roi", "vua",
        "moi", "hom", "qua", "nay", "cho", "hoi", "giup", "tim", "voi", "nha", "nhe",
    }
)

# Domain semantic concept lexicon (Vietnamese <-> English Lost & Found concepts)
# Note: Short Vietnamese homographs (e.g., "chó" vs "chợ", "đỏ" vs "đồ", "ví" vs "vì")
# use diacritic-preserving triggers in DIACRITIC_CONCEPTS to prevent false collisions.
OBJECT_CONCEPTS: dict[str, tuple[str, ...]] = {
    "obj_wallet": ("bop", "wallet", "purse", "cardholder", "bopda", "vida", "vi nam", "vi da", "vi tien"),
    "obj_headphones": ("tainghe", "tai nghe", "airpods", "airpod", "earbuds", "earphone", "headphones", "headset", "bluetooth", "tws", "buds"),
    "obj_phone": ("dienthoai", "dien thoai", "smartphone", "phone", "iphone", "samsung", "galaxy", "xiaomi", "oppo", "pixel", "mobile"),
    "obj_laptop": ("laptop", "maytinh", "may tinh", "may tinh xach tay", "macbook", "notebook", "thinkpad", "dell", "asus", "ultrabook"),
    "obj_bag": ("balo", "ba lo", "tui", "tuixach", "tui xach", "bag", "backpack", "capsach", "tote", "satchel", "vali"),
    "obj_keys": ("chiakhoa", "chia khoa", "key", "keys", "keychain", "mockhoa", "moc khoa", "smartkey", "chum khoa"),
    "obj_student_id": ("thesinhvien", "the sinh vien", "mssv", "student id", "thesv", "the sv", "idcard"),
    "obj_documents": ("giayto", "giay to", "hochieu", "ho chieu", "passport", "cccd", "cmnd", "banglai", "bang lai", "document", "documents"),
    "obj_glasses": ("matkinh", "mat kinh", "kinhcan", "kinh can", "glasses", "eyeglasses", "sunglasses"),
    "obj_watch": ("dongho", "dong ho", "watch", "smartwatch", "apple watch", "garmin"),
    "obj_pet": ("thucung", "thu cung", "corgi", "poodle", "pet", "dog", "cat", "puppy", "kitten", "cun con", "be cho"),
    "obj_umbrella": ("umbrella", "ao mua", "aomua", "o che mua", "du gap"),
    "obj_bottle": ("binhnuoc", "binh nuoc", "binh giu nhiet", "thermos", "bottle", "tumbler", "locknlock", "stanley"),
    "obj_clothing": ("aokhoac", "ao khoac", "jacket", "denim", "hoodie", "clothing"),
}

ATTRIBUTE_CONCEPTS: dict[str, tuple[str, ...]] = {
    "attr_color_brown": ("nau", "mau ca phe", "ca phe sua", "chocolate", "tan", "brown", "camel", "da bo", "dabo"),
    "attr_color_black": ("black", "dark", "charcoal", "midnight", "mau den", "op den", "gong den"),
    "attr_color_white": ("trang", "white", "kem", "cream", "ivory", "silver", "mau bac"),
    "attr_color_blue": ("xanh duong", "xanhduong", "navy", "blue", "teal", "xanh dam", "xanh nhat"),
    "attr_color_red": ("hong", "red", "pink", "crimson", "burgundy", "mau do"),
    "attr_color_green": ("xanh la", "xanhla", "xanh reu", "green", "olive", "mint"),
    "attr_material_leather": ("da bo", "leather", "suede", "vi da", "bop da"),
    "attr_loc_library": ("thuvien", "thu vien", "phongdoc", "phong doc", "library", "reading room"),
    "attr_loc_park": ("congvien", "cong vien", "park", "boho", "bo ho", "bo song", "riverside"),
    "attr_loc_cafe": ("quan cafe", "quan ca phe", "cafe", "coffee", "highlands", "phuclong", "starbucks", "canteen", "cantin", "cang tin"),
    "attr_loc_lecture": ("giangduong", "giang duong", "phonghoc", "phong hoc", "classroom", "hall", "lab"),
    "attr_loc_parking": ("baixe", "bai xe", "nhaxe", "nha xe", "parking", "garage", "hamxe", "ham xe", "ham gui xe", "bai giu xe"),
    "attr_loc_bus": ("xebuyt", "xe buyt", "bus", "tram", "benxe", "ben xe", "station", "metro"),
    "attr_loc_airport": ("sanbay", "san bay", "airport", "tan son nhat", "ga quoc noi"),
    "attr_loc_sports": ("san the thao", "the thao", "nha thi dau", "cau long", "gym"),
}

# Diacritic-sensitive triggers for ambiguous short Vietnamese words
DIACRITIC_CONCEPTS: dict[str, tuple[str, ...]] = {
    "obj_wallet": ("ví", "bóp"),
    "obj_pet": ("chó", "mèo", "cún"),
    "obj_glasses": ("kính",),
    "obj_umbrella": ("dù",),
    "attr_color_black": ("đen",),
    "attr_color_red": ("đỏ",),
    "attr_color_white": ("trắng", "bạc"),
}

CONCEPT_GROUPS: dict[str, tuple[str, ...]] = {**OBJECT_CONCEPTS, **ATTRIBUTE_CONCEPTS}

_PHONE_RE = re.compile(r"\b(?:\+?84|0)(?:3|5|7|8|9)\d{8}\b")
_EMAIL_RE = re.compile(r"\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b")
_ID_RE = re.compile(r"\b\d{9,12}\b")
_TOKEN_RE = re.compile(r"[a-z0-9]+")


def normalize_vi(text: str) -> str:
    """Lowercases text and strips Vietnamese diacritics (including đ -> d)."""
    lowered = str(text or "").lower().replace("đ", "d")
    decomposed = unicodedata.normalize("NFD", lowered)
    return "".join(ch for ch in decomposed if unicodedata.category(ch) != "Mn")


def redact_pii(text: str) -> str:
    """Redacts phone numbers, email addresses, and 9-12 digit IDs before indexing or display."""
    cleaned = _PHONE_RE.sub("[PHONE_REDACTED]", str(text or ""))
    cleaned = _EMAIL_RE.sub("[EMAIL_REDACTED]", cleaned)
    cleaned = _ID_RE.sub("[ID_REDACTED]", cleaned)
    return cleaned


def tokenize(text: str, remove_stopwords: bool = True) -> list[str]:
    """Tokenizes normalized Vietnamese/English text into alphanumeric terms."""
    norm = normalize_vi(text)
    terms = [t for t in _TOKEN_RE.findall(norm) if len(t) > 1]
    if remove_stopwords:
        return [t for t in terms if t not in STOP_WORDS]
    return terms


def extract_concepts(text: str) -> list[str]:
    """Maps Vietnamese/English phrases to domain semantic concepts (with homograph safety)."""
    lowered = str(text or "").lower()
    lowered_padded = f" {re.sub(r'[^\w]+', ' ', lowered, flags=re.UNICODE).strip()} "
    norm = normalize_vi(lowered)
    norm_padded = f" {re.sub(r'[^a-z0-9]+', ' ', norm).strip()} "

    matched: list[str] = []
    seen: set[str] = set()

    for concept, triggers in DIACRITIC_CONCEPTS.items():
        for trigger in triggers:
            if f" {trigger} " in lowered_padded:
                if concept not in seen:
                    matched.append(concept)
                    seen.add(concept)
                break

    for concept, triggers in CONCEPT_GROUPS.items():
        if concept in seen:
            continue
        for trigger in triggers:
            if f" {trigger} " in norm_padded:
                matched.append(concept)
                seen.add(concept)
                break

    return matched


def build_canonical_chunk(item: ItemDocument) -> tuple[str, str]:
    """Builds the canonical public retrieval text and SHA-256 content hash for an item."""
    kind = "Mất đồ / Lost" if item.item_type == "LOST" else "Nhặt được / Found"
    parts = [
        f"[{kind}]",
        f"Tiêu đề: {redact_pii(item.title)}",
        f"Danh mục: {item.category}",
    ]
    if item.brand:
        parts.append(f"Thương hiệu: {redact_pii(item.brand)}")
    if item.color:
        parts.append(f"Màu sắc: {redact_pii(item.color)}")
    if item.location_name:
        parts.append(f"Khu vực: {redact_pii(item.location_name)}")
    if item.description:
        parts.append(f"Mô tả: {redact_pii(item.description)}")

    chunk_text = " | ".join(parts).strip()
    content_hash = hashlib.sha256(chunk_text.encode("utf-8")).hexdigest()
    return chunk_text, content_hash


def haversine_km(lat1: float, lon1: float, lat2: float, lon2: float) -> float:
    """Computes great-circle distance in kilometers between two WGS84 coordinates."""
    d_lat = math.radians(lat2 - lat1)
    d_lon = math.radians(lon2 - lon1)
    a = (
        math.sin(d_lat / 2.0) ** 2
        + math.cos(math.radians(lat1))
        * math.cos(math.radians(lat2))
        * math.sin(d_lon / 2.0) ** 2
    )
    a = min(1.0, max(0.0, a))
    return 6371.0 * 2.0 * math.atan2(math.sqrt(a), math.sqrt(1.0 - a))
