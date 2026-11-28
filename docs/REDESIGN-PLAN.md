# Мой список — redesign 1.1

## Product structure
- Home: personal shopping dashboard, active list, quick actions, recommendations.
- Catalog: global search + barcode lookup, promotional editorial cards, grouped categories.
- Category: subcategory navigation with breadcrumbs and back navigation.
- Subcategory: starter product suggestions plus online product search.
- Shopping list: check-off, quantities, prices, totals, purchased section.
- Profile: preferences, favorites, purchase history, backup and sharing.

## Interaction rules
- Preserve and migrate the existing localStorage state (`moy-spisok-v1`).
- Never require an online catalog match to add a product.
- Product data from external catalogs is optional and must not block manual entry.
- Promo cards are editorial placeholders, not live retailer prices or offers.
- Barcode lookup must be clearly distinguished from camera scanning until a camera scanner is implemented.

## Quality gates
- JavaScript syntax validation.
- Android debug build and APK signature validation.
- Install and launch on the connected TECNO device.
- Verify navigation, category/subcategory drill-down, local add, search and persisted list.