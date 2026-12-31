# Icon catalog

> Keys of every icon bundled in the app (ADR-0021). Data store only the key. Each key has a neutral
> resource named as the key and a feminine resource with the suffix `_feminine` (BR-XCT-015), plus its
> decoration `_feminine_accent`. Every key has both versions drawn; where each comes from is in
> [icon-sources.md](icon-sources.md).
> Keys are never renamed or reused; new icons only add keys.

## Totals

| Group | Keys | Resources (neutral + feminine) |
|---|---|---|
| Category catalog (`cat_`), 15 themes | 141 | 282 |
| Account types (`acc_type_`) | 10 | 20 |
| Transaction types (`trx_`) | 4 | 8 |
| Navigation and menu (`nav_`) | 24 | 48 |
| Notification types (`ntf_`) | 13 | 26 |
| Actions (`act_`) | 40 | 80 |
| Status (`sts_`) | 7 | 14 |
| Profile icons (`avatar_`) | 24 | 48 |
| **Total** | **263** | **526** |

Goals pick their icon from the category catalog. Feminine resources: 263, one per key, tagged `feminine` in the
catalog (`variant = feminine`) and in the resource name.

## Category catalog

Offered for categories, subcategories and goals (FR-CAT-009, BR-CAT-010). Key: `cat_<theme>_<name>`;
feminine resource: `cat_<theme>_<name>_feminine`.

| Theme | Count | Keys (name part) |
|---|---|---|
| food | 10 | `food_drinks`, `groceries`, `restaurant`, `fast_food`, `coffee`, `bar`, `bakery`, `fruit`, `dessert`, `delivery` |
| shopping | 12 | `shopping_bag`, `clothes`, `shoes`, `jewelry`, `electronics`, `home_garden`, `stationery`, `tools`, `gift`, `beauty`, `cosmetics`, `kids_toys` |
| home | 10 | `house`, `rent`, `electricity`, `water`, `gas`, `maintenance`, `cleaning`, `furniture`, `property_insurance`, `services` |
| transport | 8 | `bus`, `train`, `taxi`, `plane`, `bicycle`, `business_trip`, `scooter`, `ticket` |
| vehicle | 8 | `car`, `fuel`, `parking`, `car_rental`, `leasing`, `car_repair`, `car_insurance`, `motorcycle` |
| health | 10 | `health`, `pharmacy`, `doctor`, `dentist`, `hospital`, `wellness`, `fitness`, `spa`, `glasses`, `therapy` |
| leisure | 12 | `entertainment`, `movies`, `music`, `streaming`, `games`, `books`, `sports_event`, `concert`, `hobbies`, `lottery`, `alcohol`, `smoking` |
| education | 8 | `education`, `school`, `university`, `course`, `language`, `study_books`, `notebook`, `graduation` |
| communication | 8 | `communication`, `internet`, `phone`, `mobile`, `postal`, `software`, `computer`, `subscription` |
| finance | 15 | `finance`, `bank`, `fees`, `taxes`, `fines`, `alimony`, `loan_interest`, `insurance`, `advisory`, `savings`, `investment`, `real_estate`, `collections`, `stocks`, `chattels` |
| family | 8 | `family`, `baby`, `kids`, `pets`, `pet_food`, `vet`, `charity`, `celebration` |
| travel | 8 | `travel`, `hotel`, `holidays`, `beach`, `mountain`, `luggage`, `passport`, `camping` |
| religion | 6 | `religion`, `tithe`, `offering`, `vow`, `church_event`, `candle` |
| income | 12 | `income`, `salary`, `invoice`, `bonus`, `voucher`, `grant`, `rental_income`, `interest_dividends`, `refund`, `gift_received`, `sale`, `lottery_win` |
| other | 6 | `other`, `star`, `heart`, `tag`, `question`, `box` |

## Other groups

Key: `<prefix>_<name>`; feminine resource: `<prefix>_<name>_feminine`.

| Group | Keys (name part) |
|---|---|
| Account types (`acc_type_`) | `general`, `cash`, `checking`, `credit_card`, `savings`, `bonus`, `insurance`, `investment`, `loan`, `mortgage` |
| Transaction types (`trx_`) | `income`, `expense`, `transfer`, `cash_advance` |
| Navigation and menu (`nav_`) | `home`, `accounts`, `debts`, `records`, `statistics`, `balance`, `outlook`, `cash_flow`, `spending`, `credit`, `reports`, `assets`, `planned_payments`, `budgets`, `goals`, `shopping_lists`, `warranties`, `group_sharing`, `settings`, `appearance`, `theme`, `hide_amounts`, `notifications`, `profile` |
| Notification types (`ntf_`) | `usage_reminder`, `weekly_summary`, `accounts`, `unsynced`, `budgets`, `planned_payments`, `debts`, `goals`, `sharing`, `joint_account_activity`, `friends`, `warranties`, `chat` |
| Actions (`act_`) | `add`, `edit`, `delete`, `save`, `cancel`, `confirm`, `close`, `back`, `search`, `filter`, `sort`, `share`, `calendar`, `clock`, `calculator`, `camera`, `gallery`, `more`, `expand`, `collapse`, `help`, `info`, `lock`, `unlock`, `fingerprint`, `show`, `hide`, `sync`, `logout`, `language`, `currency`, `color`, `icon_choice`, `tag`, `note`, `repeat`, `copy`, `check`, `invite`, `menu` |
| Status (`sts_`) | `success`, `warning`, `error`, `info`, `pending_upload`, `offline`, `synced` |
| Profile icons (`avatar_`) | `fox`, `cat`, `dog`, `owl`, `panda`, `rabbit`, `bear`, `koala`, `lion`, `tiger`, `penguin`, `turtle`, `hummingbird`, `butterfly`, `dolphin`, `whale`, `elephant`, `giraffe`, `monkey`, `frog`, `bee`, `hedgehog`, `deer`, `parrot` |

## Default categories

Icon of each entry of the default catalog (FR-CAT-001); the user can change it (BR-CAT-009).

| Category or subcategory | Icon key |
|---|---|
| Food & drinks | `cat_food_food_drinks` |
| Bar, café | `cat_food_coffee` |
| Groceries | `cat_food_groceries` |
| Restaurant, fast food | `cat_food_restaurant` |
| Shopping | `cat_shopping_shopping_bag` |
| Pharmacy, drugstore | `cat_health_pharmacy` |
| Electronics, accessories | `cat_shopping_electronics` |
| Home, garden | `cat_shopping_home_garden` |
| Jewelry, accessories | `cat_shopping_jewelry` |
| Pets, animals | `cat_family_pets` |
| Kids | `cat_shopping_kids_toys` |
| Stationery, tools | `cat_shopping_stationery` |
| Gifts, joy | `cat_shopping_gift` |
| Clothes & shoes | `cat_shopping_clothes` |
| Health & beauty | `cat_shopping_beauty` |
| Free time | `cat_leisure_hobbies` |
| Housing | `cat_home_house` |
| Rent | `cat_home_rent` |
| Energy, utilities | `cat_home_electricity` |
| Mortgage | `cat_finance_real_estate` |
| Maintenance, repairs | `cat_home_maintenance` |
| Property insurance | `cat_home_property_insurance` |
| Services | `cat_home_services` |
| Transportation | `cat_transport_bus` |
| Flights (long distance) | `cat_transport_plane` |
| Taxi | `cat_transport_taxi` |
| Public transport | `cat_transport_train` |
| Business trips | `cat_transport_business_trip` |
| Vehicle | `cat_vehicle_car` |
| Rentals | `cat_vehicle_car_rental` |
| Fuel | `cat_vehicle_fuel` |
| Parking | `cat_vehicle_parking` |
| Leasing | `cat_vehicle_leasing` |
| Vehicle maintenance | `cat_vehicle_car_repair` |
| Vehicle insurance | `cat_vehicle_car_insurance` |
| Life & entertainment | `cat_leisure_entertainment` |
| Alcohol, tobacco | `cat_leisure_alcohol` |
| Wellness, beauty | `cat_health_spa` |
| Charity, donations | `cat_family_charity` |
| Health care, doctor | `cat_health_doctor` |
| Culture, sport events | `cat_leisure_sports_event` |
| Active sport, fitness | `cat_health_fitness` |
| Education, personal development | `cat_education_education` |
| Life events | `cat_family_celebration` |
| Books, audio, subscriptions | `cat_leisure_books` |
| Lottery, gambling | `cat_leisure_lottery` |
| Hobbies | `cat_leisure_games` |
| TV, streaming | `cat_leisure_streaming` |
| Holidays, trips, hotels | `cat_travel_holidays` |
| Religion | `cat_religion_religion` |
| Tithes | `cat_religion_tithe` |
| Offerings | `cat_religion_offering` |
| Vows | `cat_religion_vow` |
| Events | `cat_religion_church_event` |
| Communication, PC | `cat_communication_communication` |
| Internet | `cat_communication_internet` |
| Postal services | `cat_communication_postal` |
| Software, apps, games | `cat_communication_software` |
| Phone, mobile | `cat_communication_mobile` |
| Financial expenses | `cat_finance_finance` |
| Advisory | `cat_finance_advisory` |
| Charges, fees | `cat_finance_fees` |
| Taxes | `cat_finance_taxes` |
| Fines | `cat_finance_fines` |
| Alimony | `cat_finance_alimony` |
| Loans, interest | `cat_finance_loan_interest` |
| Insurance | `cat_finance_insurance` |
| Investments | `cat_finance_investment` |
| Savings | `cat_finance_savings` |
| Real estate | `cat_finance_real_estate` |
| Collections | `cat_finance_collections` |
| Financial investments | `cat_finance_stocks` |
| Vehicles, chattels | `cat_finance_chattels` |
| Income | `cat_income_income` |
| Checks, coupons, meal vouchers | `cat_income_voucher` |
| Dues and grants | `cat_income_grant` |
| Rental income | `cat_income_rental_income` |
| Interest, dividends | `cat_income_interest_dividends` |
| Lottery, gambling (income) | `cat_income_lottery_win` |
| Alimony (income) | `cat_finance_alimony` |
| Loans, rental (income) | `cat_finance_bank` |
| Refunds (tax, purchases) | `cat_income_refund` |
| Gifts (income) | `cat_income_gift_received` |
| Salary, invoices | `cat_income_salary` |
| Sale | `cat_income_sale` |
