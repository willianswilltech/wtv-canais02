package com.wtv.canais.data

import com.wtv.canais.model.Category
import com.wtv.canais.model.Channel
import com.wtv.canais.model.EpgProgram
import com.wtv.canais.model.RealityCamera
import com.wtv.canais.model.SportGame
import com.wtv.canais.model.StandingRow
import com.wtv.canais.model.VodEpisode
import com.wtv.canais.model.VodItem

object DemoCatalog {
    // Public, reliable HLS / MP4 test streams that play cleanly in Media3 ExoPlayer
    private const val HLS_MUX = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"
    private const val HLS_SINTEL = "https://bitdash-a.akamaihd.net/content/sintel/hls/playlist.m3u8"
    private const val HLS_APPLE = "https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_fmp4/master.m3u8"
    private const val MP4_BBB = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4"
    private const val MP4_ELEPHANT = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ElephantsDream.mp4"
    private const val MP4_TEARS = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/TearsOfSteel.mp4"
    private const val MP4_BLAZES = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerBlazes.mp4"
    private const val MP4_ESCAPES = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerEscapes.mp4"
    private const val MP4_FUN = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerFun.mp4"
    private const val MP4_JOYRIDES = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerJoy.mp4"

    val categories = listOf(
        Category("fav", "★ FAVORITOS", isFavorites = true),
        Category("all", "Todos"),
        Category("abertos", "Canais Abertos"),
        Category("noticias", "Notícias"),
        Category("esportes", "Esportes"),
        Category("filmes_tv", "Filmes & Séries"),
        Category("infantil", "Infantil"),
        Category("docs", "Documentários"),
        Category("musica", "Música & Rádio"),
        Category("adulto", "Adulto 🔒", isAdult = true)
    )

    private val rawChannels = listOf(
        Channel(
            id = "ch_1", number = 101, name = "Globo SP",
            logoUrl = "https://dummyimage.com/160x160/161922/ffffff.png&text=GLOBO+SP",
            categoryId = "abertos", categoryName = "Canais Abertos",
            streamUrl = HLS_MUX,
            backupUrls = listOf(
                "4K" to HLS_MUX,
                "FHD" to HLS_SINTEL,
                "HD" to HLS_APPLE,
                "SD" to MP4_BBB
            ),
            currentShow = "SP2 · Jornal Local", nextShow = "A seguir: Jornal Nacional"
        ),
        Channel(
            id = "ch_2", number = 102, name = "Rede Cultura Plus",
            logoUrl = "https://dummyimage.com/160x160/161922/ff5a6e.png&text=CULTURA",
            categoryId = "abertos", categoryName = "Canais Abertos",
            streamUrl = HLS_SINTEL,
            backupUrls = listOf("4K" to HLS_SINTEL, "FHD" to HLS_MUX, "HD" to HLS_APPLE, "SD" to MP4_BBB),
            currentShow = "Roda Viva Especial", nextShow = "A seguir: Metrópolis"
        ),
        Channel(
            id = "ch_3", number = 103, name = "Recordar TV",
            logoUrl = "https://dummyimage.com/160x160/161922/ffffff.png&text=REC+TV",
            categoryId = "abertos", categoryName = "Canais Abertos",
            streamUrl = HLS_APPLE,
            backupUrls = listOf("FHD" to HLS_MUX, "HD" to HLS_APPLE, "SD" to MP4_TEARS),
            currentShow = "Cidade Alerta", nextShow = "A seguir: Jornal Principal"
        ),
        Channel(
            id = "ch_4", number = 201, name = "WTV News 24h",
            logoUrl = "https://dummyimage.com/160x160/2b0912/ffffff.png&text=NEWS+24",
            categoryId = "noticias", categoryName = "Notícias",
            streamUrl = HLS_MUX,
            backupUrls = listOf("4K" to HLS_MUX, "FHD" to HLS_SINTEL, "HD" to HLS_APPLE, "SD" to MP4_BBB),
            currentShow = "Plantão WTV Ao Vivo", nextShow = "A seguir: Economia & Mercado"
        ),
        Channel(
            id = "ch_5", number = 202, name = "CNN Brasil",
            logoUrl = "https://dummyimage.com/160x160/b0141a/ffffff.png&text=CNN",
            categoryId = "noticias", categoryName = "Notícias",
            streamUrl = HLS_APPLE,
            backupUrls = listOf("FHD" to HLS_SINTEL, "HD" to HLS_APPLE, "SD" to MP4_TEARS),
            currentShow = "Arena Agora", nextShow = "A seguir: Mundo em Pauta"
        ),
        Channel(
            id = "ch_6", number = 301, name = "Premiere WTV 1",
            logoUrl = "https://dummyimage.com/160x160/10291c/34c759.png&text=PREMIERE",
            categoryId = "esportes", categoryName = "Esportes",
            streamUrl = HLS_MUX,
            backupUrls = listOf("4K" to HLS_MUX, "FHD" to HLS_SINTEL, "HD" to HLS_APPLE, "SD" to MP4_BBB),
            currentShow = "Brasileirão: Flamengo x Palmeiras", nextShow = "A seguir: Troca de Passes"
        ),
        Channel(
            id = "ch_7", number = 302, name = "SporTV WTV",
            logoUrl = "https://dummyimage.com/160x160/111e33/60a5fa.png&text=SPORTV",
            categoryId = "esportes", categoryName = "Esportes",
            streamUrl = HLS_SINTEL,
            backupUrls = listOf("4K" to HLS_SINTEL, "FHD" to HLS_MUX, "HD" to HLS_APPLE, "SD" to MP4_BBB),
            currentShow = "Champions League Ao Vivo", nextShow = "A seguir: Tá na Área"
        ),
        Channel(
            id = "ch_8", number = 303, name = "ESPN Brasil",
            logoUrl = "https://dummyimage.com/160x160/300b10/ff5a6e.png&text=ESPN",
            categoryId = "esportes", categoryName = "Esportes",
            streamUrl = MP4_BLAZES,
            backupUrls = listOf("FHD" to HLS_MUX, "HD" to MP4_BLAZES, "SD" to MP4_BBB),
            currentShow = "SportsCenter Brasil", nextShow = "A seguir: Premier League Review"
        ),
        Channel(
            id = "ch_9", number = 401, name = "Telecine Premium",
            logoUrl = "https://dummyimage.com/160x160/1e1628/ffffff.png&text=TC+PREM",
            categoryId = "filmes_tv", categoryName = "Filmes & Séries",
            streamUrl = MP4_TEARS,
            backupUrls = listOf("4K" to HLS_SINTEL, "FHD" to MP4_TEARS, "HD" to HLS_APPLE, "SD" to MP4_BBB),
            currentShow = "Tears of Steel (Dublado)", nextShow = "A seguir: Sintel"
        ),
        Channel(
            id = "ch_10", number = 402, name = "HBO WTV",
            logoUrl = "https://dummyimage.com/160x160/111118/ffffff.png&text=HBO",
            categoryId = "filmes_tv", categoryName = "Filmes & Séries",
            streamUrl = HLS_SINTEL,
            backupUrls = listOf("4K" to HLS_SINTEL, "FHD" to HLS_MUX, "HD" to HLS_APPLE, "SD" to MP4_BBB),
            currentShow = "A Última Fortaleza — Ep. 04", nextShow = "A seguir: Cine Especial"
        ),
        Channel(
            id = "ch_11", number = 501, name = "WTV Kids",
            logoUrl = "https://dummyimage.com/160x160/1e88e5/ffc107.png&text=KIDS",
            categoryId = "infantil", categoryName = "Infantil",
            streamUrl = MP4_BBB,
            backupUrls = listOf("FHD" to HLS_MUX, "HD" to MP4_BBB, "SD" to MP4_FUN),
            currentShow = "Big Buck Bunny", nextShow = "A seguir: Aventuras no Parque"
        ),
        Channel(
            id = "ch_12", number = 502, name = "Gloob Play",
            logoUrl = "https://dummyimage.com/160x160/26c6da/ffffff.png&text=GLOOB",
            categoryId = "infantil", categoryName = "Infantil",
            streamUrl = MP4_FUN,
            backupUrls = listOf("FHD" to HLS_APPLE, "HD" to MP4_FUN, "SD" to MP4_BBB),
            currentShow = "Detetives do Prédio Azul", nextShow = "A seguir: Miraculous"
        ),
        Channel(
            id = "ch_13", number = 601, name = "Discovery Science",
            logoUrl = "https://dummyimage.com/160x160/0f2233/38bdf8.png&text=DISCOVERY",
            categoryId = "docs", categoryName = "Documentários",
            streamUrl = MP4_ELEPHANT,
            backupUrls = listOf("FHD" to MP4_ELEPHANT, "HD" to HLS_APPLE, "SD" to MP4_BBB),
            currentShow = "Universo Desconhecido", nextShow = "A seguir: Planeta Terra"
        ),
        Channel(
            id = "ch_14", number = 602, name = "NatGeo Wild",
            logoUrl = "https://dummyimage.com/160x160/262109/facc15.png&text=NATGEO",
            categoryId = "docs", categoryName = "Documentários",
            streamUrl = MP4_ESCAPES,
            backupUrls = listOf("FHD" to MP4_ESCAPES, "HD" to HLS_APPLE, "SD" to MP4_BBB),
            currentShow = "Reino Selvagem", nextShow = "A seguir: Grandes Felinos"
        ),
        Channel(
            id = "ch_15", number = 701, name = "WTV Rádio Hits",
            logoUrl = "https://dummyimage.com/160x160/260a14/ff5a6e.png&text=FM+HITS",
            categoryId = "musica", categoryName = "Música & Rádio",
            streamUrl = MP4_JOYRIDES,
            isRadio = true,
            currentShow = "Top 40 Brasil Ao Vivo", nextShow = "A seguir: Flashback 90s"
        ),
        Channel(
            id = "ch_16", number = 901, name = "Sexy Hot +18",
            logoUrl = "https://dummyimage.com/160x160/300712/ff4d6d.png&text=%2B18",
            categoryId = "adulto", categoryName = "Adulto 🔒",
            streamUrl = HLS_APPLE,
            isAdult = true,
            currentShow = "Conteúdo Restrito (+18)", nextShow = "Protegido por PIN"
        )
    )

    val channels: List<Channel> = ChannelQualityManager.consolidateChannels(rawChannels)

    fun buildDynamicEpg(channel: Channel): List<EpgProgram> {
        val now = System.currentTimeMillis()
        val hourMs = 3600_000L
        val slotStart = (now / hourMs) * hourMs
        val titles = listOf(
            "Edição da Manhã",
            "Especial ${channel.categoryName}",
            channel.currentShow.ifBlank { "Programa Principal" },
            channel.nextShow.removePrefix("A seguir: ").ifBlank { "Sessão Especial" },
            "Jornal da Noite",
            "Madrugada WTV"
        )
        return (-2..3).mapIndexed { idx, offset ->
            val st = slotStart + offset * hourMs
            val en = st + hourMs
            EpgProgram(
                id = "${channel.id}_epg_$idx",
                channelId = channel.id,
                title = titles[idx],
                description = "Transmissão em alta definição no canal ${channel.name} (${channel.categoryName}).",
                startMs = st,
                endMs = en,
                catchupUrl = if (offset < 0) channel.streamUrl else null
            )
        }
    }

    val vods = listOf(
        VodItem(
            id = "vod_1", title = "Tears of Steel", year = "2024", genre = "Ficção Científica · Ação",
            duration = "1h 52min", rating = "8.7",
            synopsis = "Em uma Amsterdã futurista, um grupo de guerreiros e cientistas tenta salvar a humanidade de robôs rebeldes usando tecnologia experimental.",
            posterUrl = "https://peach.blender.org/wp-content/uploads/title_anouncement.jpg?x11217",
            backdropUrl = "https://mango.blender.org/wp-content/uploads/2012/05/01_thom_celia_bridge.jpg",
            streamUrl = MP4_TEARS, categoryId = "acao", categoryName = "Ação & Sci-Fi",
            isSeries = false, isKids = false, isDualAudio = true,
            trailerYoutubeId = "R6MlUcmOul8", trailerVideoUrl = MP4_BLAZES
        ),
        VodItem(
            id = "vod_2", title = "Sintel — A Guardiã", year = "2025", genre = "Fantasia · Aventura",
            duration = "1h 38min", rating = "9.1",
            synopsis = "Uma jovem guerreira solitária percorre terras geladas e desertos em busca de seu dragão perdido, enfrentando perigos ancestrais.",
            posterUrl = "https://durian.blender.org/wp-content/uploads/2010/06/05.8b_comp_000272.jpg",
            backdropUrl = "https://durian.blender.org/wp-content/uploads/2010/09/sintel_poster.jpg",
            streamUrl = HLS_SINTEL, categoryId = "aventura", categoryName = "Aventura",
            isSeries = false, isKids = false, isDualAudio = true,
            trailerYoutubeId = "eRsGyueVLvQ", trailerVideoUrl = MP4_ESCAPES
        ),
        VodItem(
            id = "vod_3", title = "Big Buck Bunny", year = "2024", genre = "Animação · Comédia",
            duration = "1h 15min", rating = "8.9",
            synopsis = "Um coelho gigante e pacífico decide dar uma lição inesquecível em três roedores travessos que perturbam os animais da floresta.",
            posterUrl = "https://peach.blender.org/wp-content/uploads/bbb-splash.png",
            backdropUrl = "https://peach.blender.org/wp-content/uploads/poster_bunny_small.jpg",
            streamUrl = MP4_BBB, categoryId = "animacao", categoryName = "Animações",
            isSeries = false, isKids = true, isDualAudio = true,
            trailerYoutubeId = "YE7VzlLtp-4", trailerVideoUrl = MP4_FUN
        ),
        VodItem(
            id = "vod_4", title = "Elephants Dream", year = "2023", genre = "Suspense · Mistério",
            duration = "1h 28min", rating = "7.9",
            synopsis = "Proog e Emo exploram uma máquina colossal e surreal onde cada porta revela um novo enigma psicológico.",
            posterUrl = "https://orange.blender.org/wp-content/themes/orange/images/media/gallery/e_05_s.jpg",
            backdropUrl = "https://orange.blender.org/wp-content/themes/orange/images/media/gallery/e_01_s.jpg",
            streamUrl = MP4_ELEPHANT, categoryId = "suspense", categoryName = "Suspense",
            isSeries = false, isKids = false, isDualAudio = false,
            trailerVideoUrl = MP4_BLAZES
        ),
        VodItem(
            id = "vod_5", title = "Velocidade Máxima", year = "2025", genre = "Ação · Corrida",
            duration = "2h 04min", rating = "8.4",
            synopsis = "Pilotos clandestinos cruzam a América Latina em uma disputa onde cada curva vale a liberdade.",
            posterUrl = "https://dummyimage.com/400x600/181a24/ff5a6e.png&text=VELOCIDADE",
            backdropUrl = "https://dummyimage.com/1280x720/181a24/ffffff.png&text=VELOCIDADE+MAXIMA",
            streamUrl = MP4_JOYRIDES, categoryId = "acao", categoryName = "Ação & Sci-Fi",
            isSeries = false, isKids = false, isDualAudio = true,
            trailerVideoUrl = MP4_JOYRIDES
        ),
        VodItem(
            id = "vod_6", title = "O Segredo do Vale", year = "2025", genre = "Drama · Nacional",
            duration = "1h 46min", rating = "8.6",
            synopsis = "Uma família do interior descobre segredos guardados há décadas após uma tempestade isolar a cidade.",
            posterUrl = "https://dummyimage.com/400x600/1c1622/ffffff.png&text=SEGREDO+VALE",
            backdropUrl = "https://dummyimage.com/1280x720/1c1622/ffffff.png&text=O+SEGREDO+DO+VALE",
            streamUrl = MP4_ESCAPES, categoryId = "drama", categoryName = "Drama",
            isSeries = false, isKids = false, isDualAudio = false,
            trailerVideoUrl = MP4_ESCAPES
        ),
        VodItem(
            id = "vod_7", title = "Aventuras na Vila Kids", year = "2026", genre = "Infantil · Educativo",
            duration = "58min", rating = "9.0",
            synopsis = "Diversão educativa com música, desafios de matemática e muita amizade para toda a criançada.",
            posterUrl = "https://dummyimage.com/400x600/1e88e5/ffc107.png&text=VILA+KIDS",
            backdropUrl = "https://dummyimage.com/1280x720/1e88e5/ffffff.png&text=AVENTURAS+KIDS",
            streamUrl = MP4_FUN, categoryId = "educativo", categoryName = "Educativo",
            isSeries = false, isKids = true, isDualAudio = true
        ),
        // Series
        VodItem(
            id = "ser_1", title = "Código Vermelho", year = "2025", genre = "Suspense · Policial",
            duration = "2 Temporadas", rating = "9.2",
            synopsis = "Uma unidade especial de cibersegurança investiga ataques coordenados às transmissões globais de satélite.",
            posterUrl = "https://dummyimage.com/400x600/2a0b12/ff5a6e.png&text=CODIGO+VERMELHO",
            backdropUrl = "https://dummyimage.com/1280x720/2a0b12/ffffff.png&text=CODIGO+VERMELHO",
            streamUrl = HLS_MUX, categoryId = "policial", categoryName = "Policial & Crime",
            isSeries = true, isKids = false, isDualAudio = true,
            trailerYoutubeId = "R6MlUcmOul8",
            seasons = mapOf(
                1 to listOf(
                    VodEpisode("s1e1", 1, 1, "O Sinal Perdido", 48, HLS_MUX, "", "Um apagão atinge três capitais simultaneamente."),
                    VodEpisode("s1e2", 1, 2, "Rastro Digital", 45, MP4_TEARS, "", "A equipe encontra uma assinatura oculta no código."),
                    VodEpisode("s1e3", 1, 3, "Ponto Cego", 50, HLS_SINTEL, "", "Uma infiltração coloca o protocolo em risco.")
                ),
                2 to listOf(
                    VodEpisode("s2e1", 2, 1, "Reinício", 52, MP4_BLAZES, "", "Seis meses depois, um novo transmissor surge."),
                    VodEpisode("s2e2", 2, 2, "Frequência Zero", 49, MP4_ESCAPES, "", "A corrida contra o relógio chega ao limite.")
                )
            )
        ),
        VodItem(
            id = "ser_2", title = "Crônicas de Sintel", year = "2026", genre = "Fantasia · Épico",
            duration = "1 Temporada", rating = "8.8",
            synopsis = "As origens dos guardiões de dragões antes da grande travessia do norte.",
            posterUrl = "https://durian.blender.org/wp-content/uploads/2010/06/05.8b_comp_000272.jpg",
            backdropUrl = "https://durian.blender.org/wp-content/uploads/2010/09/sintel_poster.jpg",
            streamUrl = HLS_SINTEL, categoryId = "fantasia", categoryName = "Fantasia",
            isSeries = true, isKids = false, isDualAudio = true,
            seasons = mapOf(
                1 to listOf(
                    VodEpisode("cs1e1", 1, 1, "A Chama Antiga", 44, HLS_SINTEL, "", "O primeiro voo sobre as montanhas."),
                    VodEpisode("cs1e2", 1, 2, "Pacto de Cinzas", 46, MP4_TEARS, "", "Alianças improváveis são seladas.")
                )
            )
        ),
        VodItem(
            id = "ser_3", title = "Turma da Floresta", year = "2026", genre = "Infantil · Aventura",
            duration = "1 Temporada", rating = "9.4",
            synopsis = "Episódios divertidos com os amigos da floresta aprendendo a trabalhar em equipe.",
            posterUrl = "https://peach.blender.org/wp-content/uploads/bbb-splash.png",
            backdropUrl = "https://peach.blender.org/wp-content/uploads/poster_bunny_small.jpg",
            streamUrl = MP4_BBB, categoryId = "infantil_ser", categoryName = "Aventura",
            isSeries = true, isKids = true, isDualAudio = true,
            seasons = mapOf(
                1 to listOf(
                    VodEpisode("tf1e1", 1, 1, "O Dia da Grande Corrida", 24, MP4_BBB, "", "Todos preparam seus carrinhos de madeira."),
                    VodEpisode("tf1e2", 1, 2, "Mistério na Cachoeira", 22, MP4_FUN, "", "Quem pegou as frutas do piquenique?")
                )
            )
        )
    )

    val sportGames = listOf(
        SportGame("g1", "Brasileirão Série A", "Flamengo", "Palmeiras", "2 - 1", "● AO VIVO · 68'", "ch_6", "Premiere WTV 1", true),
        SportGame("g2", "Champions League", "Real Madrid", "Bayern", "1 - 1", "● AO VIVO · 41'", "ch_7", "SporTV WTV HD", true),
        SportGame("g3", "Premier League", "Arsenal", "Liverpool", "0 - 0", "● AO VIVO · 23'", "ch_8", "ESPN Brasil HD", true),
        SportGame("g4", "Brasileirão Série A", "São Paulo", "Corinthians", "20:00", "Hoje · 20:00", "ch_6", "Premiere WTV 1", false),
        SportGame("g5", "Copa do Brasil", "Atlético-MG", "Grêmio", "21:30", "Hoje · 21:30", "ch_7", "SporTV WTV HD", false)
    )

    val standings = mapOf(
        "Brasileirão Série A" to listOf(
            StandingRow(1, "Flamengo", 58, 28, 17, "+24"),
            StandingRow(2, "Palmeiras", 56, 28, 16, "+21"),
            StandingRow(3, "Botafogo", 54, 28, 16, "+18"),
            StandingRow(4, "São Paulo", 49, 28, 14, "+11"),
            StandingRow(5, "Internacional", 47, 28, 13, "+9"),
            StandingRow(6, "Bahia", 45, 28, 13, "+6")
        ),
        "Champions League" to listOf(
            StandingRow(1, "Real Madrid", 15, 6, 5, "+10"),
            StandingRow(2, "Liverpool", 15, 6, 5, "+9"),
            StandingRow(3, "Bayern", 13, 6, 4, "+8"),
            StandingRow(4, "Inter de Milão", 13, 6, 4, "+6")
        ),
        "Premier League" to listOf(
            StandingRow(1, "Liverpool", 42, 18, 13, "+22"),
            StandingRow(2, "Arsenal", 39, 18, 12, "+19"),
            StandingRow(3, "Chelsea", 36, 18, 11, "+14"),
            StandingRow(4, "Man City", 34, 18, 10, "+11")
        )
    )

    val realityCameras = listOf(
        RealityCamera("rc1", 1, "Câmera Principal · Sala", HLS_MUX),
        RealityCamera("rc2", 2, "Câmera 02 · Cozinha", HLS_SINTEL),
        RealityCamera("rc3", 3, "Câmera 03 · Área Externa", HLS_APPLE),
        RealityCamera("rc4", 4, "Câmera 04 · Confissionário", MP4_TEARS)
    )
}
