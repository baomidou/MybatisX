package com.baomidou.mybatis3.domain

import org.apache.ibatis.type.JdbcType
import org.apache.ibatis.type.TypeHandler
import java.sql.CallableStatement
import java.sql.PreparedStatement
import java.sql.ResultSet

class NestedDO(
    var id: Int? = null
) {
    inner class InnerClass : TypeHandler<Any?> {
        override fun setParameter(
            preparedStatement: PreparedStatement,
            i: Int,
            o: Any?,
            jdbcType: JdbcType?
        ) {
        }

        override fun getResult(resultSet: ResultSet, s: String): Any? = null

        override fun getResult(resultSet: ResultSet, i: Int): Any? = null

        override fun getResult(callableStatement: CallableStatement, i: Int): Any? = null
    }

    inner class InnerClassNotTypeHandler
}
