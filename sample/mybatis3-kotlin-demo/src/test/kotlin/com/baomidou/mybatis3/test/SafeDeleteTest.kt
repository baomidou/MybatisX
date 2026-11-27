package com.baomidou.mybatis3.test

/**
 * 传递的安全删除无效的测试用例
 * issue: https://github.com/baomidou/MybatisX/issues/54
 * 详细例子: https://youtrack.jetbrains.com/issue/IDEA-285485
 */
class SafeDeleteTest {

    companion object {
        private const val BAR = "bar"
        private const val TWO = "2000"

        @JvmStatic
        fun main(args: Array<String>) {
            val sample = SafeDeleteTest()
            // println(sample.test())
        }

        private fun check2(foo: String) {
            println(foo + BAR)
            println(foo + BAR)
            println(foo + BAR)
        }
    }

    private fun test(): String {
        check1("foo")
        check2("foo")
        return TWO
    }

    private fun check1(foo: String) {
        println(foo + BAR)
        println(foo + BAR)
        println(foo + BAR)
    }
}
