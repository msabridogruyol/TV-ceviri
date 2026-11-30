package com.msabri.tvceviri

/**
 * Oyuna özel argo/jargon kelimeleri → anlaşılır İngilizce. Çeviriye gitmeden önce uygulanır;
 * makine çevirisi "homie", "five-o", "tango", "exfil" gibi kelimeleri yanlış çeviriyor.
 * Kelime sınırlarıyla, büyük/küçük harf duyarsız. Belirsiz kelimeler (piece, ride, heat…) bilerek yok.
 */
object OyunArgo {
    val GTA5 = mapOf(
        "homie" to "friend", "homies" to "friends", "homeboy" to "friend", "homeboys" to "friends", "dawg" to "man",
        "bruh" to "bro", "OG" to "old-school gangster", "five-o" to "police", "po-po" to "police", "popo" to "police",
        "the pigs" to "the police", "the feds" to "the federal agents", "strapped" to "armed", "my piece" to "my gun",
        "the hood" to "the neighborhood", "my hood" to "my neighborhood", "my crib" to "my house", "your crib" to "your house",
        "ballin'" to "rich", "ballin" to "rich", "baller" to "rich guy", "cheddar" to "money", "chedda" to "money",
        "fo' sho" to "for sure", "fo sho" to "for sure", "fo' real" to "for real", "aight" to "alright", "a'ight" to "alright",
        "what up" to "what's up", "wassup" to "what's up", "sup" to "what's up", "what it do" to "what's up",
        "nah" to "no", "naw" to "no", "yo" to "hey", "hella" to "very", "playa" to "player", "trippin'" to "overreacting",
        "trippin" to "overreacting", "tripping" to "overreacting", "shawty" to "girl", "wifey" to "girlfriend", "gangbanger" to "gang member",
        "gangbangers" to "gang members", "bust a cap" to "shoot", "pop him" to "shoot him", "smoke him" to "kill him",
        "smoked him" to "killed him", "snitchin'" to "snitching", "dope fiend" to "drug addict", "fiend" to "addict",
        "ese" to "man", "holmes" to "man", "vato" to "guy", "chica" to "girl", "puta" to "bitch", "pendejo" to "idiot",
        "cholo" to "gang member", "my dude" to "my friend", "dude" to "man", "bro" to "brother"
    )

    val MW2 = mapOf(
        "copy that" to "understood", "copy," to "understood,", "roger that" to "understood", "roger," to "understood,", "tango" to "enemy", "tangos" to "enemies", "exfil" to "extraction", "infil" to "infiltration", "LZ" to "landing zone",
        "HVT" to "high-value target", "sitrep" to "situation report", "oscar mike" to "on the move", "bravo zulu" to "well done",
        "charlie mike" to "continue the mission", "check six" to "check behind you", "check your six" to "check behind you",
        "on your six" to "behind you", "watch your six" to "watch behind you", "twelve o'clock" to "straight ahead",
        "RV point" to "rendezvous point", "RV" to "rendezvous", "QRF" to "quick reaction force", "KIA" to "killed in action",
        "WIA" to "wounded", "MIA" to "missing", "ETA" to "estimated time of arrival", "AO" to "area of operations",
        "ROE" to "rules of engagement", "IED" to "roadside bomb", "PMC" to "private military company", "frag" to "grenade",
        "frags" to "grenades", "nade" to "grenade", "nades" to "grenades", "mag" to "magazine", "mags" to "magazines",
        "intel" to "intelligence", "comms" to "communications", "evac" to "evacuation", "medevac" to "medical evacuation",
        "wilco" to "will comply", "hooah" to "yes sir", "oorah" to "yes sir", "bogey" to "enemy aircraft", "bogeys" to "enemy aircraft",
        "the bird" to "the helicopter", "our bird" to "our helicopter", "hostiles" to "enemies", "hostile" to "enemy",
        "stack up" to "line up at the door", "overwatch" to "sniper cover", "op" to "operation", "ops" to "operations", "recon" to "reconnaissance",
        "tac" to "tactical", "affirm" to "yes"
    )

    val SIMS4 = mapOf(
        "sul sul" to "hello", "dag dag" to "goodbye", "nooboo" to "baby", "simoleons" to "money", "simoleon" to "money"
    )
}
