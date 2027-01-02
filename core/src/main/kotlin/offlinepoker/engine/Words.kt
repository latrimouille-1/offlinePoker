package offlinepoker.engine

import java.text.Normalizer

/** A word to draw, in both languages. Other accepted answers follow a slash. */
class Word(private val french: List<String>, private val english: List<String>) {
    val fr get() = french[0]
    val en get() = english[0]

    enum class Guess { RIGHT, CLOSE, WRONG }

    fun check(text: String): Guess {
        val guess = Words.plain(text)
        val answers = (french + english).map(Words::plain)
        return when {
            guess in answers -> Guess.RIGHT
            guess.length > 3 && answers.any { Words.distance(it, guess) == 1 } -> Guess.CLOSE
            else -> Guess.WRONG
        }
    }
}

object Words {
    private val MARKS = Regex("\\p{M}+")
    private val ARTICLES = Regex("^(les |le |la |l'|l’|une |un |des |the |an |a )")

    /** Without accents, capitals, articles nor spaces, so that only the word matters. */
    fun plain(text: String) = Normalizer.normalize(text.trim().lowercase(), Normalizer.Form.NFD).replace(MARKS, "")
        .replace("œ", "oe").replace(ARTICLES, "").filter { it.isLetterOrDigit() }

    /** The number of letters to change, add or remove. */
    fun distance(a: String, b: String): Int {
        var row = IntArray(b.length + 1) { it }
        for (i in a.indices) {
            val next = IntArray(b.length + 1)
            next[0] = i + 1
            for (j in b.indices) next[j + 1] = minOf(row[j + 1] + 1, next[j] + 1, row[j] + if (a[i] == b[j]) 0 else 1)
            row = next
        }
        return row[b.length]
    }

    val toDraw: List<Word> = """
        chat=cat; chien=dog; éléphant=elephant; girafe=giraffe; lama=llama; serpent=snake; tortue=turtle/tortoise; escargot=snail
        papillon=butterfly; araignée=spider; requin=shark; baleine=whale; pieuvre/poulpe=octopus; crabe=crab; singe=monkey; lion=lion
        manchot/pingouin=penguin; kangourou=kangaroo; crocodile=crocodile/alligator; hibou/chouette=owl; coq=rooster/cock; vache=cow; cochon=pig; mouton=sheep
        hérisson=hedgehog; écureuil=squirrel; chauve-souris=bat; abeille=bee; fourmi=ant; condor=condor; dinosaure=dinosaur; dragon=dragon
        licorne=unicorn; sirène=mermaid; fantôme=ghost; sorcière=witch; vampire=vampire; robot=robot; extraterrestre=alien; pirate=pirate
        maison=house; château=castle; igloo=igloo; tente=tent; phare=lighthouse; moulin=windmill/mill; pont=bridge; pyramide=pyramid
        église=church; prison=jail/prison; cinéma=cinema/movie theater; hôpital=hospital; école=school; ferme=farm; tour Eiffel=Eiffel Tower; Machu Picchu=Machu Picchu
        voiture=car; vélo=bicycle/bike; moto=motorcycle/motorbike; avion=plane/airplane; hélicoptère=helicopter; bateau=boat/ship; sous-marin=submarine; train=train
        tracteur=tractor; fusée=rocket; montgolfière=hot-air balloon/balloon; ambulance=ambulance; camion=truck/lorry; ancre=anchor; parachute=parachute; roue=wheel
        soleil=sun; lune=moon; étoile=star; nuage=cloud; arc-en-ciel=rainbow; éclair=lightning; volcan=volcano; montagne=mountain
        île=island; cascade=waterfall; désert=desert; forêt=forest; cactus=cactus; palmier=palm tree; champignon=mushroom; rose=rose
        tournesol=sunflower; feuille=leaf; sapin=fir tree/Christmas tree; tornade=tornado; planète=planet; vague=wave; grotte=cave; bonhomme de neige=snowman
        pomme=apple; banane=banana; fraise=strawberry; cerise=cherry; ananas=pineapple; raisin=grapes/grape; carotte=carrot; maïs=corn/maize
        pizza=pizza; hamburger=hamburger/burger; frites=fries/french fries/chips; glace=ice cream; gâteau=cake; fromage=cheese; œuf=egg; pain=bread
        baguette=baguette; croissant=croissant; café=coffee; bouteille=bottle; fourchette=fork; couteau=knife; cuillère=spoon; tasse=cup
        chaise=chair; table=table; lit=bed; lampe=lamp; fenêtre=window; porte=door; escalier=stairs; échelle=ladder
        clé=key; cadenas=padlock/lock; marteau=hammer; scie=saw; ciseaux=scissors; parapluie=umbrella; lunettes=glasses; montre=watch
        téléphone=phone/telephone; ordinateur=computer; télévision=television/TV; appareil photo=camera; livre=book; crayon=pencil; enveloppe=envelope; bougie=candle
        chapeau=hat; couronne=crown; chaussure=shoe; chaussette=sock; cravate=tie; robe=dress; poncho=poncho; sac à dos=backpack
        guitare=guitar; piano=piano; tambour=drum; trompette=trumpet; violon=violin; ballon=ball/balloon; cerf-volant=kite; dé=die/dice
        football=football/soccer; tennis=tennis; ski=skiing/ski; natation=swimming; boxe=boxing; pêche=fishing/peach; danse=dance/dancing; surf=surfing/surf
        pompier=firefighter/fireman; cuisinier=cook/chef; médecin/docteur=doctor; clown=clown; roi=king; magicien=magician/wizard; astronaute=astronaut; bébé=baby
        œil=eye; main=hand; pied=foot; cœur=heart; squelette=skeleton; moustache=moustache/mustache; dent=tooth; cerveau=brain
        mariage=wedding; anniversaire=birthday; Noël=Christmas; feu d'artifice=fireworks; trésor=treasure; carte=map/card; bombe=bomb; aimant=magnet
        sommeil=sleep; amour=love; peur=fear; rire=laugh/laughter; rêve=dream; pluie=rain; vent=wind; embouteillage=traffic jam
    """.trim().split(';', '\n').map { it.trim() }.filter { it.isNotEmpty() }.map { entry ->
        val (french, english) = entry.split('=')
        Word(french.split('/'), english.split('/'))
    }
}
