package com.tecopeco.pedidoruta.features.orders.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.tecopeco.pedidoruta.data.db.OrdersDao

class OrdersListVmFactory(
    private val dao: OrdersDao
) : ViewModelProvider.Factory {

    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(OrdersListViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return OrdersListViewModel(dao) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
