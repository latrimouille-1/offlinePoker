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
        ours=bear; loup=wolf; renard=fox; lapin=rabbit/bunny; souris=mouse; rat=rat; cheval=horse; âne=donkey
        chèvre=goat; canard=duck; poule=hen/chicken; oie=goose; cygne=swan; paon=peacock; perroquet=parrot; aigle=eagle
        pigeon=pigeon/dove; flamant rose=flamingo; autruche=ostrich; zèbre=zebra; rhinocéros=rhinoceros/rhino; hippopotame=hippopotamus/hippo; chameau/dromadaire=camel; tigre=tiger
        panda=panda; koala=koala; gorille=gorilla; cerf=deer/stag; taureau=bull; cochon d'Inde/cuy=guinea pig; hamster=hamster; castor=beaver
        phoque/otarie=seal/sea lion; dauphin=dolphin; méduse=jellyfish; étoile de mer=starfish; hippocampe=seahorse; homard=lobster; crevette=shrimp/prawn; poisson=fish
        grenouille=frog; lézard=lizard; caméléon=chameleon; ver de terre=worm/earthworm; coccinelle=ladybug/ladybird; moustique=mosquito; mouche=fly; libellule=dragonfly
        scorpion=scorpion; chenille=caterpillar; paresseux=sloth; puma=puma/cougar; tatou=armadillo; toucan=toucan; loutre=otter; taupe=mole
        ange=angel; diable=devil; fée=fairy; génie=genie; ogre=ogre; géant=giant; nain=dwarf; zombie=zombie
        momie=mummy; loup-garou=werewolf; centaure=centaur; cyclope=cyclops; chevalier=knight; princesse=princess; ninja=ninja; cow-boy=cowboy
        Viking=Viking; père Noël=Santa Claus/Father Christmas; super-héros=superhero; espion=spy; voleur=thief/robber; policier=police officer/policeman; soldat=soldier; juge=judge
        facteur=postman/mailman; fermier=farmer; boulanger=baker; coiffeur=hairdresser/barber; dentiste=dentist; infirmière=nurse; professeur=teacher; peintre=painter
        plombier=plumber; jardinier=gardener; pilote=pilot; marin=sailor; plongeur=diver; photographe=photographer; serveur=waiter; chanteur=singer
        musée=museum; théâtre=theater/theatre; stade=stadium; piscine=swimming pool/pool; aéroport=airport; gare=train station/station; port=harbor/port/harbour; restaurant=restaurant
        supermarché=supermarket; bibliothèque=library; pharmacie=pharmacy; banque=bank; hôtel=hotel; usine=factory; gratte-ciel=skyscraper; temple=temple
        cirque=circus; zoo=zoo; fontaine=fountain; puits=well; cabane=hut/cabin; barrage=dam; tunnel=tunnel; labyrinthe=maze/labyrinth
        plage=beach; lac=lake; rivière=river; colline=hill; falaise=cliff; oasis=oasis; glacier=glacier; iceberg=iceberg
        champ=field; jardin=garden; arbre=tree; fleur=flower; herbe=grass; tulipe=tulip; marguerite=daisy; trèfle=clover
        neige=snow; orage=storm/thunderstorm; brouillard=fog; tremblement de terre=earthquake; comète=comet; éclipse=eclipse; galaxie=galaxy; Saturne=Saturn
        bus=bus; taxi=taxi/cab; métro=subway/underground/metro; tramway=tram/streetcar; trottinette=scooter; skateboard=skateboard; patins à roulettes=roller skates; canoë/kayak=canoe/kayak
        voilier=sailboat/sailing boat; paquebot=cruise ship/ocean liner; téléphérique=cable car; caravane=caravan/trailer; grue=crane; bulldozer=bulldozer; feu rouge=traffic light; panneau stop=stop sign
        soucoupe volante=flying saucer/UFO; satellite=satellite; télescope=telescope; boussole=compass; valise=suitcase; passeport=passport; billet d'avion=plane ticket; carte postale=postcard
        poire=pear; orange=orange; citron=lemon; pastèque=watermelon; melon=melon; noix de coco=coconut; avocat=avocado; mangue=mango
        pomme de terre=potato; tomate=tomato; oignon=onion; ail=garlic; aubergine=eggplant/aubergine; poivron=bell pepper/pepper; piment=chili/chilli; citrouille=pumpkin
        brocoli=broccoli; radis=radish; petits pois=peas; salade=salad/lettuce; olive=olive; cacahuète=peanut; noisette=hazelnut; chocolat=chocolate
        spaghetti=spaghetti; soupe=soup; sandwich=sandwich; hot-dog=hot dog; sushi=sushi; poulet rôti=roast chicken; saucisse=sausage; steak=steak
        crêpe=pancake/crepe; gaufre=waffle; beignet=doughnut/donut; biscuit=cookie/biscuit; bonbon=candy/sweet; sucette=lollipop; miel=honey; confiture=jam
        pop-corn=popcorn; thé=tea; lait=milk; bière=beer; vin=wine; champagne=champagne; cocktail=cocktail; glaçon=ice cube
        assiette=plate; casserole=saucepan/pot; poêle=frying pan/pan; théière=teapot; grille-pain=toaster; réfrigérateur/frigo=refrigerator/fridge; four=oven; micro-ondes=microwave
        canapé=sofa/couch; armoire=wardrobe/closet; miroir=mirror; tapis=carpet/rug; coussin=cushion; oreiller=pillow; couverture=blanket; rideau=curtain
        baignoire=bathtub/bath; douche=shower; toilettes=toilet; lavabo=sink/washbasin; savon=soap; brosse à dents=toothbrush; serviette=towel; peigne=comb
        machine à laver=washing machine; aspirateur=vacuum cleaner/vacuum; balai=broom; fer à repasser=iron; poubelle=trash can/bin/dustbin; seau=bucket; éponge=sponge; cheminée=chimney/fireplace
        tournevis=screwdriver; clou=nail; vis=screw; hache=axe; pelle=shovel/spade; râteau=rake; arrosoir=watering can; brouette=wheelbarrow
        journal=newspaper; stylo=pen; règle=ruler; gomme=eraser/rubber; agrafeuse=stapler; colle=glue; calculatrice=calculator; globe=globe
        pantalon=trousers/pants; jupe=skirt; manteau=coat; gant=glove; écharpe=scarf; ceinture=belt; botte=boot; maillot de bain=swimsuit/bathing suit
        bague=ring; collier=necklace; casquette=cap; pyjama=pajamas/pyjamas; bouton=button; fermeture éclair=zipper/zip; aiguille=needle; laine=wool
        basket=basketball; rugby=rugby; golf=golf; baseball=baseball; volley=volleyball; escalade=climbing; judo=judo; équitation=horse riding/horseback riding
        tir à l'arc=archery; bowling=bowling; échecs=chess; puzzle=puzzle/jigsaw; toboggan=slide; balançoire=swing; manège=carousel/merry-go-round; grande roue=Ferris wheel/big wheel
        flûte=flute; saxophone=saxophone; harpe=harp; accordéon=accordion; microphone=microphone/mic; casque=helmet/headphones; batterie=drums/battery; note de musique=music note/note
        bouche=mouth; nez=nose; oreille=ear; langue=tongue; doigt=finger; genou=knee; barbe=beard; os=bone
        épée=sword; bouclier=shield; arc=bow; canon=cannon; flèche=arrow; drapeau=flag; statue=statue; médaille=medal
    """.trim().split(';', '\n').map { it.trim() }.filter { it.isNotEmpty() }.map { entry ->
        val (french, english) = entry.split('=')
        Word(french.split('/'), english.split('/'))
    }
}
