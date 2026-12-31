package com.yourfinanceapp.rules.icon

/**
 * The icons bundled in the app (ADR-0021). Records store only the key. Every key has a neutral resource
 * named as the key and a feminine one with the suffix `_feminine` (BR-XCT-015); the app draws the version
 * of the current theme. The backend keeps the same keys in `app.icon_catalog`, and a test checks both
 * lists are equal.
 */
object IconCatalog {
    const val FEMININE_SUFFIX = "_feminine"

    /** BR-CAT-010: category icons by theme, in the order they are offered. */
    val categoryThemes: Map<String, List<String>> = linkedMapOf(
        "food" to listOf("cat_food_food_drinks", "cat_food_groceries", "cat_food_restaurant", "cat_food_fast_food", "cat_food_coffee", "cat_food_bar", "cat_food_bakery", "cat_food_fruit", "cat_food_dessert", "cat_food_delivery"),
        "shopping" to listOf("cat_shopping_shopping_bag", "cat_shopping_clothes", "cat_shopping_shoes", "cat_shopping_jewelry", "cat_shopping_electronics", "cat_shopping_home_garden", "cat_shopping_stationery", "cat_shopping_tools", "cat_shopping_gift", "cat_shopping_beauty", "cat_shopping_cosmetics", "cat_shopping_kids_toys"),
        "home" to listOf("cat_home_house", "cat_home_rent", "cat_home_electricity", "cat_home_water", "cat_home_gas", "cat_home_maintenance", "cat_home_cleaning", "cat_home_furniture", "cat_home_property_insurance", "cat_home_services"),
        "transport" to listOf("cat_transport_bus", "cat_transport_train", "cat_transport_taxi", "cat_transport_plane", "cat_transport_bicycle", "cat_transport_business_trip", "cat_transport_scooter", "cat_transport_ticket"),
        "vehicle" to listOf("cat_vehicle_car", "cat_vehicle_fuel", "cat_vehicle_parking", "cat_vehicle_car_rental", "cat_vehicle_leasing", "cat_vehicle_car_repair", "cat_vehicle_car_insurance", "cat_vehicle_motorcycle"),
        "health" to listOf("cat_health_health", "cat_health_pharmacy", "cat_health_doctor", "cat_health_dentist", "cat_health_hospital", "cat_health_wellness", "cat_health_fitness", "cat_health_spa", "cat_health_glasses", "cat_health_therapy"),
        "leisure" to listOf("cat_leisure_entertainment", "cat_leisure_movies", "cat_leisure_music", "cat_leisure_streaming", "cat_leisure_games", "cat_leisure_books", "cat_leisure_sports_event", "cat_leisure_concert", "cat_leisure_hobbies", "cat_leisure_lottery", "cat_leisure_alcohol", "cat_leisure_smoking"),
        "education" to listOf("cat_education_education", "cat_education_school", "cat_education_university", "cat_education_course", "cat_education_language", "cat_education_study_books", "cat_education_notebook", "cat_education_graduation"),
        "communication" to listOf("cat_communication_communication", "cat_communication_internet", "cat_communication_phone", "cat_communication_mobile", "cat_communication_postal", "cat_communication_software", "cat_communication_computer", "cat_communication_subscription"),
        "finance" to listOf("cat_finance_finance", "cat_finance_bank", "cat_finance_fees", "cat_finance_taxes", "cat_finance_fines", "cat_finance_alimony", "cat_finance_loan_interest", "cat_finance_insurance", "cat_finance_advisory", "cat_finance_savings", "cat_finance_investment", "cat_finance_real_estate", "cat_finance_collections", "cat_finance_stocks", "cat_finance_chattels"),
        "family" to listOf("cat_family_family", "cat_family_baby", "cat_family_kids", "cat_family_pets", "cat_family_pet_food", "cat_family_vet", "cat_family_charity", "cat_family_celebration"),
        "travel" to listOf("cat_travel_travel", "cat_travel_hotel", "cat_travel_holidays", "cat_travel_beach", "cat_travel_mountain", "cat_travel_luggage", "cat_travel_passport", "cat_travel_camping"),
        "religion" to listOf("cat_religion_religion", "cat_religion_tithe", "cat_religion_offering", "cat_religion_vow", "cat_religion_church_event", "cat_religion_candle"),
        "income" to listOf("cat_income_income", "cat_income_salary", "cat_income_invoice", "cat_income_bonus", "cat_income_voucher", "cat_income_grant", "cat_income_rental_income", "cat_income_interest_dividends", "cat_income_refund", "cat_income_gift_received", "cat_income_sale", "cat_income_lottery_win"),
        "other" to listOf("cat_other_other", "cat_other_star", "cat_other_heart", "cat_other_tag", "cat_other_question", "cat_other_box"),
    )

    /** The other groups: account types, transaction types, navigation, notifications, actions, status, profile. */
    val otherGroups: Map<String, List<String>> = linkedMapOf(
        "account_type" to listOf("acc_type_general", "acc_type_cash", "acc_type_checking", "acc_type_credit_card", "acc_type_savings", "acc_type_bonus", "acc_type_insurance", "acc_type_investment", "acc_type_loan", "acc_type_mortgage"),
        "transaction_type" to listOf("trx_income", "trx_expense", "trx_transfer", "trx_cash_advance"),
        "navigation" to listOf("nav_home", "nav_accounts", "nav_debts", "nav_records", "nav_statistics", "nav_balance", "nav_outlook", "nav_cash_flow", "nav_spending", "nav_credit", "nav_reports", "nav_assets", "nav_planned_payments", "nav_budgets", "nav_goals", "nav_shopping_lists", "nav_warranties", "nav_group_sharing", "nav_settings", "nav_appearance", "nav_theme", "nav_hide_amounts", "nav_notifications", "nav_profile"),
        "notification_type" to listOf("ntf_usage_reminder", "ntf_weekly_summary", "ntf_accounts", "ntf_unsynced", "ntf_budgets", "ntf_planned_payments", "ntf_debts", "ntf_goals", "ntf_sharing", "ntf_joint_account_activity", "ntf_friends", "ntf_warranties", "ntf_chat"),
        "action" to listOf("act_add", "act_edit", "act_delete", "act_save", "act_cancel", "act_confirm", "act_close", "act_back", "act_search", "act_filter", "act_sort", "act_share", "act_calendar", "act_clock", "act_calculator", "act_camera", "act_gallery", "act_more", "act_expand", "act_collapse", "act_help", "act_info", "act_lock", "act_unlock", "act_fingerprint", "act_show", "act_hide", "act_sync", "act_logout", "act_language", "act_currency", "act_color", "act_icon_choice", "act_tag", "act_note", "act_repeat", "act_copy", "act_check", "act_invite", "act_menu"),
        "status" to listOf("sts_success", "sts_warning", "sts_error", "sts_info", "sts_pending_upload", "sts_offline", "sts_synced"),
        "profile" to listOf("avatar_fox", "avatar_cat", "avatar_dog", "avatar_owl", "avatar_panda", "avatar_rabbit", "avatar_bear", "avatar_koala", "avatar_lion", "avatar_tiger", "avatar_penguin", "avatar_turtle", "avatar_hummingbird", "avatar_butterfly", "avatar_dolphin", "avatar_whale", "avatar_elephant", "avatar_giraffe", "avatar_monkey", "avatar_frog", "avatar_bee", "avatar_hedgehog", "avatar_deer", "avatar_parrot"),
    )

    val categoryIcons: List<String> get() = categoryThemes.values.flatten()

    val allKeys: List<String> get() = categoryIcons + otherGroups.values.flatten()

    fun isCategoryIcon(key: String): Boolean = key in categoryIcons

    /** BR-XCT-015: the resource to draw for [key] in the neutral or the feminine theme. */
    fun resourceName(key: String, feminine: Boolean): String = if (feminine) key + FEMININE_SUFFIX else key
}
