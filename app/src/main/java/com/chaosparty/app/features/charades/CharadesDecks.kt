package com.chaosparty.app.features.charades

import com.chaosparty.app.domain.model.AgeTier

/** Original word lists for tilt charades. Everyday things only: no brands, films or famous people. */
data class CharadesDeck(val id: String, val name: String, val emoji: String, val words: List<String>, val rating: String = AgeTier.KIDS.rating)

object CharadesDecks {
    val all = listOf(
        CharadesDeck("animals", "Animals", "🐘", listOf(
            "Elephant", "Peacock", "Monkey", "Tiger", "Cobra", "Camel", "Parrot", "Crocodile", "Kangaroo", "Penguin",
            "Giraffe", "Frog", "Barn owl", "Crab", "Octopus", "Squirrel", "Buffalo", "Goat", "Rooster", "Fruit bat",
            "Dolphin", "Shark", "Butterfly", "Spider", "Tortoise", "Rabbit", "Horse", "Donkey", "Lion", "Bear",
        )),
        CharadesDeck("actions", "Actions", "🕺", listOf(
            "Brushing teeth", "Riding a bicycle", "Flying a kite", "Swimming", "Sneezing", "Taking a selfie", "Climbing a tree",
            "Ironing clothes", "Making rotis", "Washing a car", "Skipping rope", "Playing guitar", "Yawning", "Fishing",
            "Bowling a cricket ball", "Threading a needle", "Walking a dog", "Typing fast", "Catching a bus", "Drinking tea",
            "Dancing in the rain", "Rowing a boat", "Juggling", "Hammering a nail", "Blowing a balloon", "Tying a turban",
            "Drawing a kolam", "Milking a cow", "Doing yoga", "Changing a tyre",
        )),
        CharadesDeck("food", "Indian Food", "🍛", listOf(
            "Idli", "Dosa", "Vada", "Pongal", "Biryani", "Samosa", "Jalebi", "Gulab jamun", "Pani puri", "Filter coffee",
            "Chapati", "Paratha", "Sambar", "Rasam", "Curd rice", "Payasam", "Upma", "Poha", "Ladoo", "Murukku",
            "Appam", "Puttu", "Halwa", "Lassi", "Chai", "Dhokla", "Pav bhaji", "Kulfi", "Banana chips", "Mango pickle",
        )),
        CharadesDeck("jobs", "Jobs", "👩‍⚕️", listOf(
            "Doctor", "Teacher", "Farmer", "Pilot", "Chef", "Police officer", "Firefighter", "Tailor", "Barber", "Postman",
            "Dentist", "Photographer", "Magician", "Astronaut", "Mechanic", "Painter", "Lifeguard", "Referee", "Auto driver",
            "Potter", "Carpenter", "Electrician", "Nurse", "Waiter", "Librarian", "Scientist", "Singer", "Fisherman", "Judge", "Plumber",
        )),
        CharadesDeck("sports", "Sports & Games", "🏏", listOf(
            "Cricket", "Kabaddi", "Football", "Badminton", "Chess", "Carrom", "Kho kho", "Hockey", "Tennis", "Boxing",
            "Wrestling", "Archery", "Surfing", "Skating", "Basketball", "Table tennis", "Weightlifting", "Gymnastics", "Golf", "Volleyball",
            "Silambam", "Snakes and ladders", "Hide and seek", "Gilli danda", "Marathon", "High jump", "Cycling race", "Diving", "Karate", "Pallanguzhi",
        )),
        CharadesDeck("home", "Around the House", "🏠", listOf(
            "Pressure cooker", "Ceiling fan", "Mosquito net", "Toothbrush", "Umbrella", "Alarm clock", "Mirror", "Broom", "Pillow", "Remote control",
            "Bucket", "Mixer grinder", "Doorbell", "Ladder", "Scissors", "Candle", "Washing machine", "Fridge", "Television", "Comb",
            "Tiffin box", "Water bottle", "Torch", "Calendar", "Swing", "Rangoli colours", "Steel tumbler", "Grinding stone", "Hand fan", "Slippers",
        )),
        CharadesDeck("festivals", "Festivals & Celebrations", "🪔", listOf(
            "Diwali", "Pongal", "Holi", "Onam", "Eid al-Fitr", "Christmas", "Navratri", "Ganesh Chaturthi", "Raksha Bandhan", "Durga Puja",
            "Baisakhi", "Bihu", "Lohri", "Makar Sankranti", "Janmashtami", "Birthday party", "Wedding", "New Year countdown", "Bursting crackers", "Lighting lamps",
            "Kite festival", "Temple car festival", "Jallikattu", "Boat race", "Garba dance", "Exchanging sweets", "Cutting a cake", "Mehendi", "Fireworks", "School sports day",
        )),
        CharadesDeck("cricket", "Cricket", "🏏", listOf(
            "Batter", "Fast bowler", "Spin bowler", "Wicketkeeper", "Umpire", "Third umpire", "Cover drive", "Helicopter shot", "Sweep shot", "Yorker",
            "Bouncer", "Run out", "Stumping", "Clean bowled", "Diving catch", "Catch on the boundary", "No-ball", "Wide ball", "Coin toss", "Super over",
            "Out for a duck", "Century celebration", "Drinks break", "Commentator", "Mexican wave", "Gully cricket", "Rain delay", "Lifting the trophy",
            "Howzat appeal", "Hit wicket", "Sightscreen", "Padding up", "Scoreboard",
        )),
        CharadesDeck("school", "School Days", "🎒", listOf(
            "Morning assembly", "Homework", "Exam hall", "School bus", "Lunch box", "Blackboard", "Chalk dust", "Taking attendance", "Raising your hand", "Sack race",
            "Lemon and spoon race", "Science experiment", "Library", "Report card", "School bell", "PT period", "Tying a school tie", "School bag", "Pencil sharpener",
            "Geometry box", "Parent-teacher meeting", "Annual day", "Fancy dress", "Class photo", "Last bench", "Paper boat", "Paper plane", "Spelling bee",
            "Summer vacation", "Covering notebooks", "Copying from the board", "Wobbly tooth",
        )),
        CharadesDeck("travel", "Road Trips & Travel", "🚗", listOf(
            "Toll booth", "Flat tyre", "Petrol pump", "Traffic jam", "Speed breaker", "Hairpin bend", "Highway dhaba", "Roadside tea stall", "Reading a map",
            "Seat belt", "Honking horn", "Car sickness", "Packing a suitcase", "Ticket checker", "Railway platform", "Upper berth", "Auto rickshaw",
            "Airport security check", "Window seat", "Pitching a tent", "Campfire", "Sunrise point", "Houseboat", "Toy train", "Mountain trek",
            "Tour guide", "Souvenir shop", "Monkey grabbing snacks", "Selfie point", "Roasted corn seller", "Boarding pass", "Luggage trolley",
        )),
        CharadesDeck("wedding", "Wedding Day", "💐", listOf(
            "Baraat", "Haldi ceremony", "Sangeet dance", "Garland exchange", "Wedding band", "Dhol player", "Groom on a horse", "Bride's entry",
            "Wedding photographer", "Wedding buffet", "Hiding the groom's shoes", "Showering flower petals", "Bidaai", "Gift envelope", "Reception stage",
            "Invitation card", "Draping a saree", "Wearing a sherwani", "Flower decorations", "Wedding DJ", "Nadaswaram player", "Banana-leaf feast",
            "Cousins dancing", "Wedding car", "Sweet box", "Tying a safa", "Wedding cake", "Group photo", "Wedding pandal", "Return gift",
        )),
    )

    /** Decks allowed for an age tier (every current deck is kids-safe), in [language] when translated. */
    fun forTier(tier: AgeTier, language: String = "en") = all.filter { tier.allows(it.rating) }.map { localized(it, language) }

    /**
     * The deck with its name and words in [language] (assets/content/i18n/<lang>/charades.json, machine-written,
     * needs native review). Words are adapted, not literal, so a translation may swap an item; it keeps the count.
     */
    fun localized(deck: CharadesDeck, language: String): CharadesDeck {
        val t = com.chaosparty.app.data.content.PromptI18n.deck(deck.id, language) ?: return deck
        return deck.copy(name = t.name, words = t.words.ifEmpty { deck.words })
    }

    fun get(id: String) = all.firstOrNull { it.id == id } ?: all.first()
}
