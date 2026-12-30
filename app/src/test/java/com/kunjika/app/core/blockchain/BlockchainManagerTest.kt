package com.kunjika.app.core.blockchain

import com.kunjika.app.data.local.blockchain.BlockEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockchainManagerTest {

    private fun buildChain(count: Int): List<BlockEntity> {
        val blocks = mutableListOf<BlockEntity>()
        var prevHash = "0"
        for (i in 1..count) {
            val block = BlockEntity(
                id = i.toLong(),
                previousHash = prevHash,
                contentHash = BlockchainManager.computeHash("item-$i"),
                action = if (i == 1) "PIN_CREATE" else "CREATE",
                timestamp = 1_700_000_000_000L + i * 1000L,
                signature = "sig-$i"
            )
            blocks.add(block)
            prevHash = BlockchainManager.computeBlockLinkHash(block)
        }
        return blocks
    }

    @Test
    fun `valid chain passes hash linkage and signature verification`() {
        val chain = buildChain(4)
        assertTrue(BlockchainManager.verifyChainWithVerifier(chain) { it.signature.startsWith("sig-") })
        assertTrue(BlockchainManager.verifyChainWithVerifier(emptyList()) { true })
    }

    @Test
    fun `tampered block content breaks subsequent link hash`() {
        val chain = buildChain(4).toMutableList()
        chain[1] = chain[1].copy(contentHash = BlockchainManager.computeHash("tampered"))

        assertFalse(BlockchainManager.verifyChainWithVerifier(chain) { true })
    }

    @Test
    fun `invalid signature fails chain verification`() {
        val chain = buildChain(3)
        assertFalse(BlockchainManager.verifyChainWithVerifier(chain) { it.id != 2L })
    }
}
