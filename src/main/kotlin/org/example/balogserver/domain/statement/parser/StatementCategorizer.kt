package org.example.balogserver.domain.statement.parser

import org.example.balogserver.domain.category.domain.Category
import org.example.balogserver.domain.category.domain.Category.*
import org.example.balogserver.domain.ledger.domain.TransactionCondition.Companion.normalize
import org.example.balogserver.domain.transaction.domain.Transaction.TransactionType

/** 흔한 가맹점과 파일에 적힌 업종만 나눈다. 모르면 '카테고리 없음'으로 두고 내 규칙에 맡긴다. */
object StatementCategorizer {
    private val TITLES = listOf(
        CAFE_SNACK to words("스타벅스 이디야 투썸 메가커피 메가엠지씨 컴포즈 빽다방 커피 카페 던킨 배스킨 파리바게뜨 뚜레쥬르 베이커리 공차"),
        CONVENIENCE_MART_MISC to words("gs25 씨유 세븐일레븐 이마트 홈플러스 롯데마트 미니스톱 다이소 코스트코 편의점 하나로마트 슈퍼마켓"),
        FOOD to words("배달의민족 우아한형제들 요기요 쿠팡이츠 맥도날드 버거킹 롯데리아 맘스터치 식당 김밥 치킨 피자 국밥 분식 써브웨이 본죽"),
        TRANSPORT_CAR to words("카카오t 카카오모빌리티 택시 티머니 이즐 캐시비 코레일 한국철도 에스알 고속버스 주유소 주차 하이패스 버스 지하철 쏘카"),
        SHOPPING to words("하이마트 전자랜드 쿠팡 네이버페이 11번가 g마켓 지마켓 옥션 무신사 지그재그 에이블리 마켓컬리 컬리 ssg 알리익스프레스 아디다스 나이키 유니클로"),
        BEAUTY to words("올리브영 미용실 헤어 네일"),
        HEALTH_FITNESS to words("약국 병원 의원 치과 한의원 헬스 필라테스 피트니스"),
        HOBBY_LEISURE to words("넷플릭스 netflix 유튜브 youtube 스포티파이 spotify 멜론 디즈니 티빙 웨이브 cgv 메가박스 롯데시네마 스팀 steam 넥슨 노래 pc방 피씨방"),
        TRAVEL_STAY to words("야놀자 여기어때 에어비앤비 airbnb 호텔 항공 아고다"),
        EDUCATION to words("교보문고 예스24 알라딘 학원 인프런 클래스101 서점"),
        LIVING to words("통신 skt sk텔레콤 kt lgu+ 유플러스 도시가스 한국전력 관리비 수도요금 보험"),
    )
    private val HINTS = listOf(
        CAFE_SNACK to words("커피 카페 제과 베이커리"),
        CONVENIENCE_MART_MISC to words("편의점 마트 슈퍼 할인점"),
        FOOD to words("음식 한식 중식 일식 양식 식당 패스트푸드 주점"),
        TRANSPORT_CAR to words("교통 택시 주유 주차 철도 버스"),
        HEALTH_FITNESS to words("약국 병원 의원 의료 치과 스포츠"),
        BEAUTY to words("미용 화장품"),
        TRAVEL_STAY to words("숙박 여행 항공 호텔"),
        EDUCATION to words("교육 학원 서적 서점"),
        HOBBY_LEISURE to words("영화 공연 게임 오락 레저"),
        LIVING to words("통신 보험 공과금"),
        SHOPPING to words("쇼핑 백화점 의류 전자상거래"),
        ATM_WITHDRAWAL to words("atm 현금출금 cd출금"),
        TRANSFER to words("이체 송금"),
    )
    private val CU = Regex("^cu([^a-z]|$)")
    private val CARD_BILL = Regex("^(신한|kb|국민|kb국민|삼성|현대|롯데|우리|하나|비씨|bc|nh|농협|nh농협|씨티|ibk|기업)카드(주식회사|\\(주\\)|대금|자동이체|출금|결제|\\d)*$")

    /** 통장에서 나간 카드값. 카드 파일의 결제와 두 번 세지 않으려고 가린다. */
    fun isCardBill(title: String, hint: String?): Boolean {
        val name = normalize(title)
        return CARD_BILL.matches(name) || listOf(name, hint?.let(::normalize).orEmpty()).any { "카드대금" in it || "카드결제대금" in it || "카드값" in it }
    }

    fun categorize(title: String, hint: String?, type: TransactionType): Category {
        val name = normalize(title)
        val kind = hint?.let(::normalize).orEmpty()
        if (type == TransactionType.INCOME) {
            return when {
                listOf("급여", "월급", "상여").any { it in name || it in kind } -> SALARY
                HINTS.last().second.any(kind::contains) -> TRANSFER
                else -> UNCATEGORIZED
            }
        }
        if (CU.containsMatchIn(name)) return CONVENIENCE_MART_MISC
        // 이름이 긴 것부터 견줘 '쿠팡이츠'가 '쿠팡'에 먼저 걸리지 않게 한다.
        val match = TITLES.flatMap { (category, words) -> words.map { it to category } }.filter { (word, _) -> if (word.length <= 2 && word.all { it in 'a'..'z' }) name.startsWith(word) else word in name }
        return match.maxByOrNull { it.first.length }?.second
            ?: HINTS.firstOrNull { (_, words) -> words.any(kind::contains) }?.first
            ?: UNCATEGORIZED
    }

    private fun words(text: String) = text.split(' ')
}
