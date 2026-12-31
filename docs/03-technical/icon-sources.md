# Icon sources

Where the drawable of each icon key comes from (ADR-0035). Keys and their meaning are in
[icon-catalog.md](icon-catalog.md).

- **Tabler Icons 3.56.0** (MIT), line style with round caps, 24 dp, converted to vector drawables and tinted
  at run time. 237 of the 263 keys use it. When the set was chosen, Tabler covered 240 keys and Material Symbols
  Rounded 236, so Tabler was chosen; the profile icons were drawn later for a consistent set.
- **Drawn** by the project team in the same style: the 26 keys marked "drawn" below (the 24 profile icons, car
  insurance and vow).
- Within the category picker no icon repeats. Across groups an icon repeats on purpose when it is the same
  concept (the piggy bank for the savings category and the savings account type).
- **Feminine versions**: every key has one, drawn by the project team. It is the neutral silhouette scaled to
  80 % toward the lower left corner, with a decoration (heart, flower, star or sweet) in the upper right
  corner. It is two layers, `<key>_feminine` and `<key>_feminine_accent`, each tinted by the theme or the
  user's color (DEC-161).
- Licenses: `app/src/main/assets/licenses/` and the credits file of the app.

## Categories

| Key | Tabler icon |
|---|---|
| `cat_food_food_drinks` | `soup` |
| `cat_food_groceries` | `basket` |
| `cat_food_restaurant` | `tools-kitchen-2` |
| `cat_food_fast_food` | `burger` |
| `cat_food_coffee` | `coffee` |
| `cat_food_bar` | `glass-full` |
| `cat_food_bakery` | `bread` |
| `cat_food_fruit` | `apple` |
| `cat_food_dessert` | `ice-cream` |
| `cat_food_delivery` | `moped` |
| `cat_shopping_shopping_bag` | `shopping-bag` |
| `cat_shopping_clothes` | `shirt` |
| `cat_shopping_shoes` | `shoe` |
| `cat_shopping_jewelry` | `diamond` |
| `cat_shopping_electronics` | `device-laptop` |
| `cat_shopping_home_garden` | `plant-2` |
| `cat_shopping_stationery` | `paperclip` |
| `cat_shopping_tools` | `tool` |
| `cat_shopping_gift` | `gift` |
| `cat_shopping_beauty` | `mood-happy` |
| `cat_shopping_cosmetics` | `brush` |
| `cat_shopping_kids_toys` | `horse-toy` |
| `cat_home_house` | `home-2` |
| `cat_home_rent` | `key` |
| `cat_home_electricity` | `bolt` |
| `cat_home_water` | `droplet` |
| `cat_home_gas` | `flame` |
| `cat_home_maintenance` | `hammer` |
| `cat_home_cleaning` | `wash` |
| `cat_home_furniture` | `armchair` |
| `cat_home_property_insurance` | `home-shield` |
| `cat_home_services` | `tools` |
| `cat_transport_bus` | `bus` |
| `cat_transport_train` | `train` |
| `cat_transport_taxi` | `car-suv` |
| `cat_transport_plane` | `plane` |
| `cat_transport_bicycle` | `bike` |
| `cat_transport_business_trip` | `briefcase` |
| `cat_transport_scooter` | `scooter` |
| `cat_transport_ticket` | `ticket` |
| `cat_vehicle_car` | `car` |
| `cat_vehicle_fuel` | `gas-station` |
| `cat_vehicle_parking` | `parking` |
| `cat_vehicle_car_rental` | `car-garage` |
| `cat_vehicle_leasing` | `file-certificate` |
| `cat_vehicle_car_repair` | `car-crash` |
| `cat_vehicle_car_insurance` | **drawn** |
| `cat_vehicle_motorcycle` | `motorbike` |
| `cat_health_health` | `heart-plus` |
| `cat_health_pharmacy` | `pill` |
| `cat_health_doctor` | `stethoscope` |
| `cat_health_dentist` | `dental` |
| `cat_health_hospital` | `building-hospital` |
| `cat_health_wellness` | `yoga` |
| `cat_health_fitness` | `barbell` |
| `cat_health_spa` | `massage` |
| `cat_health_glasses` | `eyeglass-2` |
| `cat_health_therapy` | `brain` |
| `cat_leisure_entertainment` | `masks-theater` |
| `cat_leisure_movies` | `movie` |
| `cat_leisure_music` | `music` |
| `cat_leisure_streaming` | `device-tv` |
| `cat_leisure_games` | `device-gamepad-2` |
| `cat_leisure_books` | `book` |
| `cat_leisure_sports_event` | `ball-football` |
| `cat_leisure_concert` | `microphone-2` |
| `cat_leisure_hobbies` | `puzzle` |
| `cat_leisure_lottery` | `clover` |
| `cat_leisure_alcohol` | `bottle` |
| `cat_leisure_smoking` | `smoking` |
| `cat_education_education` | `books` |
| `cat_education_school` | `backpack` |
| `cat_education_university` | `building-community` |
| `cat_education_course` | `presentation` |
| `cat_education_language` | `language` |
| `cat_education_study_books` | `book-2` |
| `cat_education_notebook` | `notebook` |
| `cat_education_graduation` | `school` |
| `cat_communication_communication` | `messages` |
| `cat_communication_internet` | `wifi` |
| `cat_communication_phone` | `phone` |
| `cat_communication_mobile` | `device-mobile` |
| `cat_communication_postal` | `mailbox` |
| `cat_communication_software` | `code` |
| `cat_communication_computer` | `device-desktop` |
| `cat_communication_subscription` | `repeat` |
| `cat_finance_finance` | `currency-dollar` |
| `cat_finance_bank` | `building-bank` |
| `cat_finance_fees` | `receipt-2` |
| `cat_finance_taxes` | `receipt-tax` |
| `cat_finance_fines` | `gavel` |
| `cat_finance_alimony` | `users-plus` |
| `cat_finance_loan_interest` | `percentage` |
| `cat_finance_insurance` | `umbrella` |
| `cat_finance_advisory` | `user-check` |
| `cat_finance_savings` | `coins` |
| `cat_finance_investment` | `chart-line` |
| `cat_finance_real_estate` | `building` |
| `cat_finance_collections` | `report-money` |
| `cat_finance_stocks` | `chart-candle` |
| `cat_finance_chattels` | `packages` |
| `cat_family_family` | `users-group` |
| `cat_family_baby` | `baby-carriage` |
| `cat_family_kids` | `mood-kid` |
| `cat_family_pets` | `paw` |
| `cat_family_pet_food` | `bone` |
| `cat_family_vet` | `vaccine` |
| `cat_family_charity` | `heart-handshake` |
| `cat_family_celebration` | `confetti` |
| `cat_travel_travel` | `world` |
| `cat_travel_hotel` | `building-skyscraper` |
| `cat_travel_holidays` | `sun` |
| `cat_travel_beach` | `beach` |
| `cat_travel_mountain` | `mountain` |
| `cat_travel_luggage` | `luggage` |
| `cat_travel_passport` | `id` |
| `cat_travel_camping` | `tent` |
| `cat_religion_religion` | `building-church` |
| `cat_religion_tithe` | `coin` |
| `cat_religion_offering` | `pray` |
| `cat_religion_vow` | **drawn** |
| `cat_religion_church_event` | `calendar-heart` |
| `cat_religion_candle` | `candle` |
| `cat_income_income` | `moneybag` |
| `cat_income_salary` | `businessplan` |
| `cat_income_invoice` | `file-invoice` |
| `cat_income_bonus` | `medal` |
| `cat_income_voucher` | `discount` |
| `cat_income_grant` | `certificate` |
| `cat_income_rental_income` | `building-estate` |
| `cat_income_interest_dividends` | `chart-arrows-vertical` |
| `cat_income_refund` | `receipt-refund` |
| `cat_income_gift_received` | `gift-card` |
| `cat_income_sale` | `tags` |
| `cat_income_lottery_win` | `trophy` |
| `cat_other_other` | `category` |
| `cat_other_star` | `star` |
| `cat_other_heart` | `heart` |
| `cat_other_tag` | `tag` |
| `cat_other_question` | `question-mark` |
| `cat_other_box` | `box` |

## Account types

| Key | Tabler icon |
|---|---|
| `acc_type_general` | `wallet` |
| `acc_type_cash` | `cash` |
| `acc_type_checking` | `building-bank` |
| `acc_type_credit_card` | `credit-card` |
| `acc_type_savings` | `pig-money` |
| `acc_type_bonus` | `gift-card` |
| `acc_type_insurance` | `shield-check` |
| `acc_type_investment` | `trending-up` |
| `acc_type_loan` | `report-money` |
| `acc_type_mortgage` | `home-dollar` |

## Transaction types

| Key | Tabler icon |
|---|---|
| `trx_income` | `arrow-down-left` |
| `trx_expense` | `arrow-up-right` |
| `trx_transfer` | `arrows-left-right` |
| `trx_cash_advance` | `cash-banknote` |

## Navigation

| Key | Tabler icon |
|---|---|
| `nav_home` | `home` |
| `nav_accounts` | `wallet` |
| `nav_debts` | `heart-handshake` |
| `nav_records` | `list-details` |
| `nav_statistics` | `chart-bar` |
| `nav_balance` | `scale` |
| `nav_outlook` | `chart-arrows` |
| `nav_cash_flow` | `arrows-down-up` |
| `nav_spending` | `chart-donut` |
| `nav_credit` | `credit-card` |
| `nav_reports` | `report` |
| `nav_assets` | `building-bank` |
| `nav_planned_payments` | `calendar-repeat` |
| `nav_budgets` | `chart-pie` |
| `nav_goals` | `target` |
| `nav_shopping_lists` | `list-check` |
| `nav_warranties` | `certificate` |
| `nav_group_sharing` | `users-group` |
| `nav_settings` | `settings` |
| `nav_appearance` | `palette` |
| `nav_theme` | `moon` |
| `nav_hide_amounts` | `eye-off` |
| `nav_notifications` | `bell` |
| `nav_profile` | `user` |

## Notifications

| Key | Tabler icon |
|---|---|
| `ntf_usage_reminder` | `alarm` |
| `ntf_weekly_summary` | `report-analytics` |
| `ntf_accounts` | `wallet` |
| `ntf_unsynced` | `cloud-off` |
| `ntf_budgets` | `chart-pie` |
| `ntf_planned_payments` | `calendar-event` |
| `ntf_debts` | `heart-handshake` |
| `ntf_goals` | `target` |
| `ntf_sharing` | `share` |
| `ntf_joint_account_activity` | `users` |
| `ntf_friends` | `user-plus` |
| `ntf_warranties` | `certificate` |
| `ntf_chat` | `message-circle` |

## Actions

| Key | Tabler icon |
|---|---|
| `act_add` | `plus` |
| `act_edit` | `pencil` |
| `act_delete` | `trash` |
| `act_save` | `device-floppy` |
| `act_cancel` | `circle-x` |
| `act_confirm` | `circle-check` |
| `act_close` | `x` |
| `act_back` | `arrow-left` |
| `act_search` | `search` |
| `act_filter` | `filter` |
| `act_sort` | `sort-descending` |
| `act_share` | `share` |
| `act_calendar` | `calendar` |
| `act_clock` | `clock` |
| `act_calculator` | `calculator` |
| `act_camera` | `camera` |
| `act_gallery` | `photo` |
| `act_more` | `dots-vertical` |
| `act_expand` | `chevron-down` |
| `act_collapse` | `chevron-up` |
| `act_help` | `help` |
| `act_info` | `info-circle` |
| `act_lock` | `lock` |
| `act_unlock` | `lock-open` |
| `act_fingerprint` | `fingerprint` |
| `act_show` | `eye` |
| `act_hide` | `eye-off` |
| `act_sync` | `refresh` |
| `act_logout` | `logout` |
| `act_language` | `language` |
| `act_currency` | `currency-dollar` |
| `act_color` | `palette` |
| `act_icon_choice` | `icons` |
| `act_tag` | `tag` |
| `act_note` | `note` |
| `act_repeat` | `repeat` |
| `act_copy` | `copy` |
| `act_check` | `check` |
| `act_invite` | `user-plus` |
| `act_menu` | `menu-2` |

## States

| Key | Tabler icon |
|---|---|
| `sts_success` | `circle-check` |
| `sts_warning` | `alert-triangle` |
| `sts_error` | `alert-circle` |
| `sts_info` | `info-circle` |
| `sts_pending_upload` | `cloud-upload` |
| `sts_offline` | `wifi-off` |
| `sts_synced` | `cloud-check` |

## Avatars

| Key | Tabler icon |
|---|---|
| `avatar_fox` | **drawn** |
| `avatar_cat` | **drawn** |
| `avatar_dog` | **drawn** |
| `avatar_owl` | **drawn** |
| `avatar_panda` | **drawn** |
| `avatar_rabbit` | **drawn** |
| `avatar_bear` | **drawn** |
| `avatar_koala` | **drawn** |
| `avatar_lion` | **drawn** |
| `avatar_tiger` | **drawn** |
| `avatar_penguin` | **drawn** |
| `avatar_turtle` | **drawn** |
| `avatar_hummingbird` | **drawn** |
| `avatar_butterfly` | **drawn** |
| `avatar_dolphin` | **drawn** |
| `avatar_whale` | **drawn** |
| `avatar_elephant` | **drawn** |
| `avatar_giraffe` | **drawn** |
| `avatar_monkey` | **drawn** |
| `avatar_frog` | **drawn** |
| `avatar_bee` | **drawn** |
| `avatar_hedgehog` | **drawn** |
| `avatar_deer` | **drawn** |
| `avatar_parrot` | **drawn** |
