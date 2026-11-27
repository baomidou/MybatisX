package com.baomidou.mybatis3.domain

data class BlogTitleContentDTO(
    var title: String? = null,
    var content: String? = null,
    var childOther: BlogTitleContentDTOChild = BlogTitleContentDTOChild(),
    var childList: MutableList<BlogTitleContentDTOChild> = mutableListOf()
)
