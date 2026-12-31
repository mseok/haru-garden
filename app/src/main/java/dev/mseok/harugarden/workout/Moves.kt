package dev.mseok.harugarden.workout

/** What one repetition means on screen. A breath is one slow in-and-out, used for holds so nobody holds their breath. */
enum class RepUnit(val label: String) { REP("회"), PER_SIDE("회씩"), BREATH("호흡"), SECONDS("초") }

/**
 * Every movement the workout can show. [lower] and [lift] are the breathing cues for the two halves of a rep.
 * The drawing for each one lives in MoveFigure.kt.
 */
enum class Move(
    val label: String,
    val cue: String,
    val lower: String = "들이쉬며 내려가기",
    val lift: String = "내쉬며 올라오기",
    val unit: RepUnit = RepUnit.REP,
    val search: String = label,
) {
    // 몸풀기
    MARCH("제자리 걷기", "무릎을 편하게 올리고 팔도 같이 흔들어요.", "편하게 숨쉬기", "편하게 숨쉬기", RepUnit.SECONDS),
    SHOULDER_CIRCLE("어깨 돌리기", "큰 원을 그리듯 천천히 뒤로 돌려요.", "편하게 숨쉬기", "편하게 숨쉬기", RepUnit.SECONDS),
    SKY_REACH_SQUAT("스쿼트하고 하늘 뻗기", "얕게 앉았다가 일어서며 두 팔을 위로 뻗어요.", "들이쉬며 앉기", "내쉬며 뻗기", RepUnit.SECONDS),
    WRIST_PREP("손목 풀기", "네 발 자세에서 체중을 앞뒤로 살살 옮겨요.", "편하게 숨쉬기", "편하게 숨쉬기", RepUnit.SECONDS),

    // 밀기
    WALL_PUSHUP("벽 푸시업", "머리부터 발뒤꿈치까지 일직선. 팔꿈치는 몸 쪽으로.", lift = "내쉬며 밀기"),
    DESK_PUSHUP("책상 푸시업", "밀리지 않는 책상이나 싱크대를 짚어요.", lift = "내쉬며 밀기", search = "인클라인 푸시업"),
    CHAIR_PUSHUP("낮은 의자 푸시업", "의자를 벽에 붙여 고정하고 앉는 면을 짚어요.", lift = "내쉬며 밀기", search = "인클라인 푸시업"),
    PUSHUP("푸시업", "가슴이 바닥에 거의 닿을 때까지, 허리는 꺾지 않기.", lift = "내쉬며 밀기"),
    DIAMOND_PUSHUP("다이아몬드 푸시업", "두 손을 가슴 아래에 모아요. 팔꿈치가 벌어지지 않게.", lift = "내쉬며 밀기"),

    // 당기기: 철봉 없이
    PRONE_W("엎드려 W 당기기", "엎드려서 팔꿈치를 옆구리로 당기며 날개뼈를 모아요.", "들이쉬며 뻗기", "내쉬며 당기기", search = "프론 W 레이즈"),
    BACKPACK_ROW("백팩 로우", "책 넣은 가방을 두 손으로. 등은 펴고 배꼽 쪽으로 당겨요.", "들이쉬며 내리기", "내쉬며 당기기"),
    ONE_ARM_BACKPACK_ROW("한 팔 백팩 로우", "한 손은 의자를 짚고, 팔꿈치를 뒤로 보내요.", "들이쉬며 내리기", "내쉬며 당기기", RepUnit.PER_SIDE, "원암 덤벨 로우"),

    // 당기기: 철봉
    SCAP_PULL("매달려 어깨 내리기", "팔꿈치는 편 채로 어깨만 아래로 끌어내려요.", "들이쉬며 풀기", "내쉬며 당기기", search = "스캡 풀업"),
    ASSISTED_PULLUP("발 보조 풀업", "의자에 발을 얹고 필요한 만큼만 다리로 도와요.", "들이쉬며 내려가기", "내쉬며 당기기"),
    NEGATIVE_PULLUP("천천히 내려오는 풀업", "의자를 딛고 위에서 시작해 3~5초 동안 내려와요. 숨은 계속.", "내쉬며 천천히 내려오기", "의자 딛고 올라가기", search = "네거티브 풀업"),
    PULLUP("풀업", "맨 아래에서 팔을 다 펴고, 반동 없이 당겨요.", "들이쉬며 내려가기", "내쉬며 당기기"),

    // 앉기
    CHAIR_SQUAT("의자 앉았다 일어나기", "엉덩이를 뒤로 보내 의자에 살짝 닿으면 일어나요.", "들이쉬며 앉기", "내쉬며 일어서기", search = "박스 스쿼트 맨몸"),
    SQUAT("스쿼트", "무릎은 발끝 방향으로. 발바닥 전체로 밀어요.", "들이쉬며 앉기", "내쉬며 일어서기"),
    SPLIT_SQUAT("스플릿 스쿼트", "앞뒤로 벌린 채 그대로 위아래로만 움직여요.", "들이쉬며 내려가기", "내쉬며 일어서기", RepUnit.PER_SIDE),
    BULGARIAN_SQUAT("불가리안 스플릿 스쿼트", "뒷발등을 의자에 얹고 앞다리로 버텨요.", "들이쉬며 내려가기", "내쉬며 일어서기", RepUnit.PER_SIDE),
    SHRIMP_SQUAT("슈림프 스쿼트", "한 다리로 앉아 뒷무릎이 바닥에 살짝 닿으면 일어나요.", "들이쉬며 내려가기", "내쉬며 일어서기", RepUnit.PER_SIDE),

    // 엉덩이와 뒷다리
    BRIDGE("글루트 브리지", "발로 바닥을 밀어 엉덩이를 올려요. 허리는 꺾지 않기.", "들이쉬며 내리기", "내쉬며 올리기"),
    RDL("맨몸 힙힌지", "무릎은 살짝만 굽히고 엉덩이를 뒤로 쭉 보내요.", "들이쉬며 숙이기", "내쉬며 일어서기", search = "맨몸 루마니안 데드리프트"),
    SINGLE_LEG_RDL("한 발 힙힌지", "벽에 손을 짚어도 돼요. 골반이 돌아가지 않게.", "들이쉬며 숙이기", "내쉬며 일어서기", RepUnit.PER_SIDE, "싱글 레그 데드리프트"),
    SLIDE_NEGATIVE("뒤꿈치 미끄러뜨리기", "브리지에서 양말 신은 발을 천천히 밀어내고 엉덩이를 내려요.", "내쉬며 밀어내기", "들이쉬며 다시 준비", search = "햄스트링 슬라이드 네거티브"),
    SLIDE_CURL("뒤꿈치 끌어오기", "엉덩이를 든 채로 발을 밀었다가 다시 끌어와요.", "들이쉬며 밀기", "내쉬며 끌어오기", search = "햄스트링 슬라이드"),

    // 몸통
    HEEL_TAP("힐탭", "누워서 한 발씩 바닥을 톡. 허리는 바닥에 붙이기.", "내쉬며 내리기", "들이쉬며 돌아오기", RepUnit.PER_SIDE, "데드버그 힐탭"),
    DEAD_BUG("데드버그", "반대쪽 팔과 다리를 같이 뻗어요. 허리는 바닥에.", "내쉬며 뻗기", "들이쉬며 돌아오기", RepUnit.PER_SIDE),
    BIRD_DOG("버드독", "네 발 자세에서 반대쪽 팔과 다리를 길게.", "내쉬며 뻗기", "들이쉬며 돌아오기", RepUnit.PER_SIDE),
    PLANK("플랭크", "숨을 멈추지 말고, 소리 나게 천천히 쉬어요.", "들이쉬기", "내쉬기", RepUnit.BREATH),
    SHOULDER_TAP("플랭크 숄더탭", "골반을 흔들지 않고 반대쪽 어깨를 톡.", "편하게 숨쉬기", "내쉬며 톡", RepUnit.PER_SIDE),

    // 마무리
    SLOW_WALK("천천히 걷기", "갑자기 멈추지 말고 숨이 편해질 때까지 걸어요.", "편하게 숨쉬기", "편하게 숨쉬기", RepUnit.SECONDS),
    CHEST_STRETCH("가슴 펴기", "뒤에서 두 손을 잡고 가슴을 열어요.", "들이쉬기", "내쉬기", RepUnit.SECONDS),
    CALF_STRETCH("종아리 늘리기", "벽을 짚고 뒷발 뒤꿈치를 바닥에 붙여요. 중간에 발을 바꿔요.", "들이쉬기", "내쉬기", RepUnit.SECONDS),
    DEEP_BREATH("서서 깊은 숨", "코로 들이쉬고 입으로 길게 내쉬어요.", "들이쉬기", "길게 내쉬기", RepUnit.SECONDS),
}
